import type { Env } from "../env.ts";
import { sha256Hex } from "../shared/logic.ts";
import { parseFileLink, serveFileLink } from "../gateway/gateway-files.ts";
import { DOWNLOAD_PATH_PREFIX, GatewayPath } from "../gateway/gateway-path.ts";
import { readBodyText } from "../gateway/forward-input.ts";
import { NO_STORE } from "../shared/json-reply.ts";
import { setObject } from "./set-object.ts";
import { SET_ID } from "./set-oauth.ts";
import type { PhoneContext } from "./set-phone.ts";
import { SET_REQUEST_LIMIT_MS } from "./set-reads.ts";
import { findSetSecret, openSeal, seal } from "./set-seal.ts";

export const TRANSFER_PATH = DOWNLOAD_PATH_PREFIX + "device.";
export const TRANSFER_HEADER = "x-receptor-transfer";
const SOURCE = "x-receptor-source";
const FILENAME = "x-receptor-filename";
const MAX_LINK_CHARS = 4096;

export async function issueTransfer(env: Env, { id, key, origin }: PhoneContext, membership: string) {
  const secret = findSetSecret(env);
  if (!secret) return null;
  return seal(secret, origin + TRANSFER_HEADER, { id, generation: await sha256Hex(key), membership, until: Date.now() + SET_REQUEST_LIMIT_MS });
}

function denied() {
  return new Response(null, { status: 404, headers: NO_STORE });
}

export async function serveTransfer(req: Request, url: URL, env: Env, routeKey: string, secret: string) {
  const { origin, pathname } = url;
  const proof = req.headers.get(TRANSFER_HEADER);
  if (!proof || url.search || pathname.length > MAX_LINK_CHARS) return denied();
  const permit = await openSeal(secret, origin + TRANSFER_HEADER, proof);
  if (!permit || typeof permit.id !== "string" || !SET_ID.test(permit.id) || typeof permit.generation !== "string" ||
      typeof permit.until !== "number" || permit.until <= Date.now()) return denied();
  const roster = await setObject(env, permit.id).transferMembers(permit.generation);
  const caller = roster?.members.find(m => m.membership === permit.membership);
  if (!roster || !caller) return denied();
  const callerPhone = env.PHONE.get(env.PHONE.idFromName(caller.phoneId));
  if (!await callerPhone.supportsDeviceSets(roster.account)) return denied();
  const context = origin + TRANSFER_PATH + permit.id;
  if (req.method === "POST" && pathname === TRANSFER_PATH) {
    const body = await readBodyText(req);
    if (!body || body.length > MAX_LINK_CHARS) return denied();
    const form = new URLSearchParams(body);
    const raw = form.get("url");
    const target = roster.members.find(m => m.device === form.get("device"));
    if (!target || target === caller || !raw || !URL.canParse(raw)) return denied();
    const link = new URL(raw);
    if (link.origin !== origin || link.href !== origin + link.pathname || !link.pathname.startsWith(DOWNLOAD_PATH_PREFIX)) return denied();
    const parsed = await parseFileLink(link.pathname, routeKey);
    if (parsed?.phoneId !== caller.phoneId || link.pathname.split("/").length !== 4) return denied();
    const sealed = await seal(secret, context, { source: caller.membership, target: target.membership, path: link.pathname });
    return new Response(origin + TRANSFER_PATH + sealed, { headers: NO_STORE });
  }
  if (req.method !== "GET") return denied();
  const link = await openSeal(secret, context, pathname.slice(TRANSFER_PATH.length));
  if (!link || link.target !== caller.membership || typeof link.path !== "string") return denied();
  const source = roster.members.find(m => m.membership === link.source);
  if (!source) return denied();
  const phone = env.PHONE.get(env.PHONE.idFromName(source.phoneId));
  if (!await phone.supportsDeviceSets(roster.account)) return denied();
  const response = await serveFileLink(req, new URL(link.path, origin), env, routeKey, origin, GatewayPath.Download, roster.account);
  if (response.status !== 200) {
    await response.body?.cancel();
    return denied();
  }
  response.headers.set(SOURCE, source.device);
  response.headers.set(FILENAME, link.path.split("/")[3]);
  return response;
}
