import { isMcpResource } from "../gateway/gateway-path.ts";
import { SET_KEY } from "../sets/set-oauth.ts";
import { startedInAndroidBrowser } from "./sign-in-start.ts";

const MAX_QUERY_CHARS = 16_384;
const RELAY_PARAMS = ["code", "state", "iss", "error"];
const SCRIPT_SCHEMES = new Set(["javascript:", "data:", "vbscript:", "blob:", "file:"]);

export interface AgentRequest {
  clientId: string;
  redirect: string;
  codeChallenge: string | null;
  state: string | null;
  scope: string | null;
  staysInBrowser: boolean;
}

export function parseAuthorizeQuery(query: URLSearchParams, origin: string): AgentRequest | null {
  const agent = parseAgentRequest(query, origin);
  return agent?.codeChallenge ? agent : null;
}

export function parseAgentRequest(query: URLSearchParams, origin: string): AgentRequest | null {
  if (query.toString().length > MAX_QUERY_CHARS || [...query.keys()].some((key) => query.getAll(key).length !== 1)) return null;
  const clientId = query.get("client_id");
  const redirect = query.get("redirect_uri");
  const codeChallenge = query.get("code_challenge");
  if (!clientId || query.get("response_type") !== "code" || query.get("code_challenge_method") !== "S256") return null;
  if ((codeChallenge !== null && !SET_KEY.test(codeChallenge)) || redirect === null || !isUsableRedirect(redirect)) return null;
  if (query.has("resource") && !isMcpResource(query.get("resource"), origin)) return null;
  return { clientId, redirect, codeChallenge, state: query.get("state"), scope: query.get("scope"), staysInBrowser: startedInAndroidBrowser(query) };
}

function isUsableRedirect(redirect: string): boolean {
  if (!URL.canParse(redirect)) return false;
  const url = new URL(redirect);
  return !url.hash && !SCRIPT_SCHEMES.has(url.protocol) && !RELAY_PARAMS.some((param) => url.searchParams.has(param));
}

export function buildKeptQuery({ clientId, redirect, scope }: AgentRequest): string {
  const query = new URLSearchParams({ client_id: clientId, redirect_uri: redirect, response_type: "code", code_challenge_method: "S256" });
  if (scope !== null) query.set("scope", scope);
  return query.toString();
}

export function buildAgentCallback({ redirect, state }: AgentRequest, code: string, origin: string): string {
  const back = new URL(redirect);
  back.searchParams.set("code", code);
  if (state !== null) back.searchParams.set("state", state);
  back.searchParams.set("iss", origin);
  return back.href;
}

export type PhoneCallback = { kind: "code"; code: string } | { kind: "declined" } | { kind: "unusable" };

export function parsePhoneCallback(location: string, { redirect }: AgentRequest, nonce: string, origin: string): PhoneCallback {
  if (!URL.canParse(location)) return { kind: "unusable" };
  const back = new URL(location);
  if (back.searchParams.get("error") === "access_denied") return { kind: "declined" };
  const code = back.searchParams.get("code");
  if (!code || back.searchParams.get("state") !== nonce || back.searchParams.get("iss") !== origin) return { kind: "unusable" };
  for (const param of ["state", "iss", "code"]) back.searchParams.delete(param);
  return isSameAddress(back, new URL(redirect)) ? { kind: "code", code } : { kind: "unusable" };
}

function isSameAddress(one: URL, other: URL): boolean {
  one.searchParams.sort();
  other.searchParams.sort();
  return one.href === other.href;
}
