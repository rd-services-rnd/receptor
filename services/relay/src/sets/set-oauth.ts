import type { Env } from "../env.ts";
import { buildPkceChallenge, randomHex, sha256Hex } from "../shared/logic.ts";
import { setObject } from "./set-object.ts";
import { openSeal, seal } from "./set-seal.ts";
import { buildJsonReply, NO_STORE } from "../shared/json-reply.ts";
import { isMcpResource } from "../gateway/gateway-path.ts";
import { buildRetryReply, TOO_MANY_RENEWALS } from "../gateway/retry-reply.ts";
import { UNCOUNTED_WINDOW_SECONDS, UncountedRequest } from "../usage/uncounted-requests.ts";

const PREFIX = "set1.";
const CODE_MS = 60_000;
const ACCESS_SECONDS = 900;
const REFRESH_MS = 30 * 86400_000;
const VERIFIER = /^[a-zA-Z0-9._~-]{43,128}$/;
const NONCE_BYTES = 16;
export const SET_ID = /^[a-f0-9]{32}$/;
export const SET_KEY = /^[A-Za-z0-9_-]{43}$/;

export interface SetGrant {
  id: string;
  key: string;
  clientHash: string;
}

export function isSetCredential(value: string | null): value is string {
  return !!value && value.startsWith(PREFIX);
}

async function issue(secret: string, origin: string, kind: string, data: object, ttlMs: number) {
  return PREFIX + await seal(secret, origin + "/" + kind, { ...data, nonce: randomHex(NONCE_BYTES), expiresAtMs: Date.now() + ttlMs });
}

async function read(secret: string, origin: string, kind: string, token: string) {
  if (!isSetCredential(token)) return null;
  const data = await openSeal(secret, origin + "/" + kind, token.slice(PREFIX.length));
  if (!data || typeof data.expiresAtMs !== "number" || data.expiresAtMs <= Date.now()) return null;
  const { id, key, clientHash } = data;
  if (typeof id !== "string" || !SET_ID.test(id) || typeof key !== "string" || !SET_KEY.test(key) || typeof clientHash !== "string") return null;
  return { grant: { id, key, clientHash }, data, issuedAt: data.expiresAtMs - (kind === "code" ? CODE_MS : kind === "access" ? ACCESS_SECONDS * 1000 : REFRESH_MS) };
}

export async function issueSetCode(secret: string, origin: string, grant: SetGrant, redirect: string, pkce: string) {
  return issue(secret, origin, "code", { ...grant, redirect, pkce }, CODE_MS);
}

export async function readSetAccess(secret: string, origin: string, token: string) {
  return (await read(secret, origin, "access", token))?.grant ?? null;
}

export async function exchangeSetGrant(env: Env, secret: string, origin: string, form: URLSearchParams, field: "code" | "refresh_token", token: string) {
  const invalid = () => buildJsonReply({ error: "invalid_grant" }, 400, NO_STORE);
  const input = await read(secret, origin, field, token);
  const clientId = form.get("client_id");
  if (!input || !clientId || await sha256Hex(clientId) !== input.grant.clientHash) return invalid();
  if (form.has("resource") && !isMcpResource(form.get("resource"), origin)) return invalid();
  if (field === "code") {
    const verifier = form.get("code_verifier");
    if (!verifier || !VERIFIER.test(verifier) || await buildPkceChallenge(verifier) !== input.data.pkce || form.get("redirect_uri") !== input.data.redirect) return invalid();
  }
  const access = await issue(secret, origin, "access", input.grant, ACCESS_SECONDS * 1000);
  const refresh = await issue(secret, origin, "refresh_token", input.grant, REFRESH_MS);
  const set = setObject(env, input.grant.id);
  const roster = await set.roster();
  if (!roster) return invalid();
  const owner = env.OWNER.get(env.OWNER.idFromName(roster.account));
  if (field === "code") {
    if (!await owner.saveAgentSet(input.grant.id, input.issuedAt, input.grant.clientHash)) {
      await set.abandonSignIn(roster.account);
      return invalid();
    }
  } else {
    if (await owner.isBlocked(input.issuedAt)) return invalid();
    if (!await owner.admitUncounted(UncountedRequest.SignIn, Date.now())) return buildRetryReply(...TOO_MANY_RENEWALS, UNCOUNTED_WINDOW_SECONDS);
  }
  const pair = { access_token: access, refresh_token: refresh };
  const context = origin + "/refresh/" + input.grant.id;
  const replayKey = field === "refresh_token" ? await buildPkceChallenge(context + token) : null;
  const sealed = replayKey && await seal(replayKey, context, pair);
  const hash = await sha256Hex(token);
  const next = await sha256Hex(refresh);
  const generation = await sha256Hex(input.grant.key);
  const result = await set.rotate(hash, next, sealed ? { sealed, accessHash: await sha256Hex(access) } : null, generation);
  if (!result) return invalid();
  if (field === "code") await tellPhonesAppReady(env, (await set.roster())?.members ?? []);
  const reply = result === true ? pair : replayKey && await openSeal(replayKey, context, result.sealed);
  if (!reply || typeof reply.access_token !== "string" || typeof reply.refresh_token !== "string") return invalid();
  const elapsedSeconds = result === true ? 0 : Math.ceil(result.ageMs / 1000);
  return buildJsonReply({ ...reply, token_type: "Bearer", expires_in: ACCESS_SECONDS - elapsedSeconds }, 200, NO_STORE);
}

async function tellPhonesAppReady(env: Env, members: readonly { phoneId: string; connectionRef?: string }[]): Promise<void> {
  await Promise.all(members.map(({ phoneId, connectionRef }) => env.PHONE.get(env.PHONE.idFromName(phoneId)).tellAppReady(connectionRef)
    .catch(() => { console.warn("Phone not told about a finished sign-in; it is told when it next connects"); })));
}
