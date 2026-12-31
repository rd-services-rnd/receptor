import { isSameHex, randomHex, sha256Hex } from "../shared/logic.ts";
import { NO_STORE } from "../shared/json-reply.ts";
import { AUTHORIZE_PATH, SIGNIN_PATH } from "../gateway/gateway-path.ts";
import { saveAccountEmail } from "./account-email.ts";
import { endOwnerSession, type OwnerAuth, isAccountBlocked } from "./owner-auth.ts";
import { finishOidc, startOidc } from "./owner-oidc.ts";
import { buildKeyForm, buildMessagePage, buildSignInPage, SIGNED_OUT_COOKIE, SIGNED_OUT_SECONDS } from "./owner-pages.ts";
import type { OwnerRequest } from "./owner-request.ts";
import { buildCookie, fetchCachedKeySet, findCookie, type OwnerSession, verifyClerkToken } from "./owner-session.ts";
import { AGENT_SIGN_IN_SECONDS, buildSessionCookie, type RelaySession, SESSION_SECONDS, signSession } from "./relay-session.ts";

const ATTEMPT_COOKIE = "__Host-receptor-attempt";
const ATTEMPT_SECONDS = 10;
const KEY_PATTERN = /^[0-9a-f]{64}$/;
export const KEY_FIELD = "key";
const NEXT_FIELD = "next";

export async function serveSignInPage(request: OwnerRequest): Promise<Response> {
  const { req, url, origin, auth } = request;
  if (auth.kind === "oidc" && url.searchParams.has("state")) return finishOidcSignIn(req, url, auth);
  const next = parseNext(url.searchParams.get(NEXT_FIELD), request);
  if (next === null) return buildIncompletePage();
  switch (auth.kind) {
    case "oidc": return startOidc(auth.config, origin, next);
    case "clerk": return buildSignInPage(auth.signIn, next, randomHex(16));
    case "key":
    case "none": return buildKeyForm(url.pathname + url.search, auth.kind, false);
  }
}

export async function serveSignIn(request: OwnerRequest, form: URLSearchParams): Promise<Response> {
  const { url, origin, auth, env } = request;
  if (auth.kind === "oidc") return new Response("Not found", { status: 404 });
  const next = parseNext(form.get(NEXT_FIELD) ?? url.searchParams.get(NEXT_FIELD), request);
  if (next === null) return buildIncompletePage();
  if (auth.kind !== "clerk") {
    if (!await isOwnerKey(auth.key.hash, form)) return buildKeyForm(url.pathname + url.search, auth.kind, true);
    return completeSignIn(auth, origin, auth.key.owner, Date.now(), next);
  }
  const verified = await verifyClerkToken(form.get("token"), auth.signIn, origin, Date.now(), fetchCachedKeySet);
  if (verified === null || await isAccountBlocked(env, verified)) return buildUnfinishedPage(url, next);
  await saveAccountEmail(env, auth, verified);
  return completeSignIn(auth, origin, verified, verified.issuedAtMs, next);
}

async function finishOidcSignIn(req: Request, url: URL, auth: Extract<OwnerAuth, { kind: "oidc" }>): Promise<Response> {
  const finished = await finishOidc(req, url, auth.config);
  if (finished.kind === "refused") return finished.reply;
  const reply = await completeSignIn(auth, url.origin, finished.owner, Date.now(), finished.next);
  reply.headers.append("Set-Cookie", finished.clearAttempt);
  reply.headers.set("Referrer-Policy", "no-referrer");
  return reply;
}

export async function isOwnerKey(hash: string, form: URLSearchParams): Promise<boolean> {
  const value = form.get(KEY_FIELD);
  return value !== null && form.size === 1 && KEY_PATTERN.test(value) && isSameHex(await sha256Hex(value), hash);
}

async function completeSignIn(auth: OwnerAuth, origin: string, owner: OwnerSession, issuedAtMs: number, next: string): Promise<Response> {
  const seconds = auth.kind === "none" ? AGENT_SIGN_IN_SECONDS : SESSION_SECONDS;
  const session: RelaySession = { accountId: owner.accountId, accountLabel: owner.accountLabel, issuedAtMs };
  const reply = new Response(null, { status: 303, headers: { Location: next, "Cache-Control": "no-store" } });
  reply.headers.append("Set-Cookie", buildSessionCookie(await signSession(auth.signer, origin, session, seconds), seconds));
  reply.headers.append("Set-Cookie", buildCookie(ATTEMPT_COOKIE, "1", ATTEMPT_SECONDS));
  return reply;
}

export async function serveSignOut({ req, origin, auth, env }: OwnerRequest): Promise<Response> {
  await endOwnerSession(req, origin, auth, env);
  return clearSignIn(new Response(null, { status: 204, headers: NO_STORE }), auth);
}

export async function serveOtherAccount(request: OwnerRequest, form: URLSearchParams): Promise<Response> {
  const { req, origin, auth, env } = request;
  const next = parseNext(form.get(NEXT_FIELD), request);
  if (next === null) return buildIncompletePage();
  await endOwnerSession(req, origin, auth, env);
  return clearSignIn(new Response(null, { status: 303, headers: { ...NO_STORE, Location: toSignInUrl(next) } }), auth);
}

function clearSignIn(reply: Response, auth: OwnerAuth): Response {
  reply.headers.append("Set-Cookie", buildSessionCookie("", 0));
  reply.headers.append("Set-Cookie", buildCookie(ATTEMPT_COOKIE, "", 0));
  if (auth.kind === "clerk") reply.headers.append("Set-Cookie", `${SIGNED_OUT_COOKIE}=1; Path=/; Max-Age=${SIGNED_OUT_SECONDS}; Secure; SameSite=Lax`);
  return reply;
}

export function buildSignInRedirect(req: Request, url: URL, next: string): Response {
  if (findCookie(req.headers.get("Cookie"), ATTEMPT_COOKIE) !== null) return buildUnfinishedPage(url, next);
  return new Response(null, { status: 302, headers: { Location: toSignInUrl(next), "Cache-Control": "no-store" } });
}

function toSignInUrl(next: string): string {
  return `${SIGNIN_PATH}?${NEXT_FIELD}=${encodeURIComponent(next)}`;
}

function buildUnfinishedPage(url: URL, next: string): Response {
  console.warn("Owner sign-in unfinished");
  return buildMessagePage(401, "Sign-in didn't finish", "If it fails again, check that your browser allows cookies for this site.", { href: new URL(toSignInUrl(next), url).href, label: "Try signing in again" });
}

function buildIncompletePage(): Response {
  return buildMessagePage(400, "Can't sign in", "This sign-in link is incomplete. Start again from the app or page that sent you here.");
}

function parseNext(value: string | null, { origin, auth, isPage }: OwnerRequest): string | null {
  if (!value || !value.startsWith("/") || value.startsWith("//") || value.includes("\\")) return null;
  const url = new URL(value, origin);
  if (url.origin !== origin || !isPage(url.pathname) || (auth.kind === "none" && url.pathname !== AUTHORIZE_PATH)) return null;
  return url.pathname + url.search;
}
