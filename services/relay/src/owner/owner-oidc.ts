import * as oauth from "oauth4webapi";
import { encodeBase64Url, decodeBase64Url, hmacSha256Hex, isSameHex, sha256Hex } from "../shared/logic.ts";
import { buildCookie, findCookie, parseAccountLabel, type OwnerSession } from "./owner-session.ts";
import { SIGNIN_PATH } from "../gateway/gateway-path.ts";
import { NO_STORE } from "../shared/json-reply.ts";

export interface OidcEnv {
  OIDC_ISSUER?: string;
  OIDC_CLIENT_ID?: string;
  OIDC_CLIENT_SECRET?: string;
  OIDC_SUBJECTS?: string;
}

export interface Oidc {
  issuer: URL;
  client: oauth.Client;
  secret?: string;
  subjects: string[];
  signingKey: string;
  host: string;
}

const ATTEMPT = "__Host-receptor-oidc";
const ATTEMPT_SECONDS = 600;
const MAX_NEXT_BYTES = 2400;
const MAX_SUBJECTS = 32;
const encoder = new TextEncoder();

export function parseOidc(env: OidcEnv & { PUBLIC_HOST?: string; GATEWAY_ROUTE_KEY?: string }): Oidc | null {
  if (!env.PUBLIC_HOST || !env.GATEWAY_ROUTE_KEY || !env.OIDC_ISSUER || !env.OIDC_CLIENT_ID?.trim() || !env.OIDC_SUBJECTS) return null;
  try {
    const issuer = new URL(env.OIDC_ISSUER);
    if (issuer.protocol !== "https:" || issuer.username || issuer.password || issuer.search || issuer.hash) return null;
    const subjects: unknown = JSON.parse(env.OIDC_SUBJECTS);
    if (!Array.isArray(subjects) || !subjects.length || subjects.length > MAX_SUBJECTS ||
        !subjects.every(s => typeof s === "string" && /^[!-~]{1,255}$/.test(s) && s !== "*")) return null;
    return { issuer, client: { client_id: env.OIDC_CLIENT_ID }, secret: env.OIDC_CLIENT_SECRET,
      subjects, signingKey: env.GATEWAY_ROUTE_KEY, host: env.PUBLIC_HOST };
  } catch {
    console.warn("Invalid OIDC settings");
    return null;
  }
}

export type OidcFinish = { kind: "signed-in"; owner: OwnerSession; next: string; clearAttempt: string } | { kind: "refused"; reply: Response };

export function toOidcProof(config: Oidc): string {
  return JSON.stringify(["oidc", config.issuer.href, config.client.client_id]);
}

async function toOwner(config: Oidc, subject: string): Promise<OwnerSession> {
  const hash = await sha256Hex(JSON.stringify(["oidc", config.issuer.href, config.client.client_id, subject]));
  return { accountId: "oidc_" + hash, accountLabel: parseAccountLabel("owner-" + hash.slice(0, 12) + "@" + config.host) };
}

export async function permitsOidcAccount(config: Oidc, id: string): Promise<boolean> {
  for (const subject of config.subjects) if ((await toOwner(config, subject)).accountId === id) return true;
  return false;
}

function stateTag(config: Oidc, origin: string, value: string) {
  return hmacSha256Hex(config.signingKey, JSON.stringify(["oidc-state", origin, config.issuer.href, config.client.client_id, value]));
}

async function discover(config: Oidc) {
  const response = await oauth.discoveryRequest(config.issuer, { signal: AbortSignal.timeout(10000) });
  return oauth.processDiscoveryResponse(config.issuer, response);
}

function refused(): Response {
  return new Response(null, { status: 403, headers: { ...NO_STORE, "Set-Cookie": buildCookie(ATTEMPT, "", 0) } });
}

export async function startOidc(config: Oidc, origin: string, next: string): Promise<Response> {
  const bytes = encoder.encode(next);
  if (bytes.length > MAX_NEXT_BYTES) return refused();
  try {
    const server = await discover(config);
    if (!server.authorization_endpoint) return refused();
    const url = new URL(server.authorization_endpoint);
    if (url.protocol !== "https:" || url.username || url.password || url.hash) return refused();
    const verifier = oauth.generateRandomCodeVerifier();
    const nonce = oauth.generateRandomNonce();
    const value = [Date.now(), verifier, nonce, encodeBase64Url(bytes)].join(".");
    const state = await stateTag(config, origin, value);
    const params = { response_type: "code", scope: "openid", client_id: config.client.client_id,
      redirect_uri: origin + SIGNIN_PATH, state, nonce, code_challenge_method: "S256",
      code_challenge: await oauth.calculatePKCECodeChallenge(verifier) };
    for (const [name, value] of Object.entries(params)) url.searchParams.set(name, value);
    return new Response(null, { status: 302, headers: { ...NO_STORE, Location: url.href,
      "Set-Cookie": buildCookie(ATTEMPT, value, ATTEMPT_SECONDS), "Referrer-Policy": "no-referrer" } });
  } catch {
    console.warn("OIDC discovery failed");
    return refused();
  }
}

export async function finishOidc(req: Request, url: URL, config: Oidc): Promise<OidcFinish> {
  const value = findCookie(req.headers.get("Cookie"), ATTEMPT);
  if (!value || value.length > 3800) return { kind: "refused", reply: refused() };
  const [issued, verifier, nonce, encoded, ...rest] = value.split(".");
  const ageMs = Date.now() - Number(issued);
  if (rest.length || !verifier || !nonce || !encoded || !Number.isFinite(ageMs) || ageMs < 0 || ageMs > ATTEMPT_SECONDS * 1000) return { kind: "refused", reply: refused() };
  const state = await stateTag(config, url.origin, value);
  if (!isSameHex(url.searchParams.get("state") ?? "", state)) return { kind: "refused", reply: refused() };
  const bytes = decodeBase64Url(encoded);
  if (!bytes) return { kind: "refused", reply: refused() };
  const next = new TextDecoder().decode(bytes);
  if (!next.startsWith("/") || new URL(next, url.origin).origin !== url.origin) return { kind: "refused", reply: refused() };
  try {
    const server = await discover(config);
    const params = oauth.validateAuthResponse(server, config.client, url, state);
    const auth = config.secret ? oauth.ClientSecretPost(config.secret) : oauth.None();
    const response = await oauth.authorizationCodeGrantRequest(server, config.client, auth, params,
      url.origin + SIGNIN_PATH, verifier, { signal: AbortSignal.timeout(10000) });
    const tokens = await oauth.processAuthorizationCodeResponse(server, config.client, response, { expectedNonce: nonce, requireIdToken: true });
    await oauth.validateApplicationLevelSignature(server, response, { signal: AbortSignal.timeout(10000) });
    const claims = oauth.getValidatedIdTokenClaims(tokens);
    if (!claims || !config.subjects.includes(claims.sub)) return { kind: "refused", reply: refused() };
    return { kind: "signed-in", owner: await toOwner(config, claims.sub), next, clearAttempt: buildCookie(ATTEMPT, "", 0) };
  } catch {
    console.warn("OIDC sign-in refused");
    return { kind: "refused", reply: refused() };
  }
}
