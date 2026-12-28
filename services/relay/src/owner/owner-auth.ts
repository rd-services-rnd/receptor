import type { Env } from "../env.ts";
import { type Oidc, parseOidc, permitsOidcAccount, toOidcProof } from "./owner-oidc.ts";
import { type OwnerSession, type OwnerSignIn, parseAccountLabel, parseOwnerSignIn } from "./owner-session.ts";
import { findSignedSession, type RelaySession, type SessionSigner } from "./relay-session.ts";

export interface OwnerKey {
  hash: string;
  owner: OwnerSession;
}

export type OwnerAuth = { signer: SessionSigner } & (
  | { kind: "oidc"; config: Oidc }
  | { kind: "clerk"; signIn: OwnerSignIn }
  | { kind: "key" | "none"; key: OwnerKey }
);

const KEY_HASH = /^[a-f0-9]{64}$/;

export function parseOwnerAuth(env: Env): OwnerAuth | null {
  const mode = env.OWNER_AUTH ?? "key";
  const signingKey = env.GATEWAY_ROUTE_KEY;
  if (!signingKey) return null;
  if (mode === "oidc") {
    const config = parseOidc(env);
    return config && { kind: "oidc", config, signer: { signingKey, proof: toOidcProof(config) } };
  }
  if (mode === "clerk") {
    const signIn = parseOwnerSignIn(env);
    return signIn && { kind: "clerk", signIn, signer: { signingKey, proof: JSON.stringify(["clerk", signIn.issuer]) } };
  }
  if (mode !== "key" && mode !== "none") return null;
  const hash = mode === "key" ? env.OWNER_KEY_HASH : env.SETUP_KEY_HASH;
  const label = env.PUBLIC_HOST ? parseAccountLabel("owner@" + env.PUBLIC_HOST) : null;
  if (!hash || !KEY_HASH.test(hash) || !label) return null;
  return { kind: mode, key: { hash, owner: { accountId: mode, accountLabel: label } }, signer: { signingKey, proof: JSON.stringify([mode, hash]) } };
}

export async function findOwnerSession(req: Request, origin: string, auth: OwnerAuth, env: Env): Promise<RelaySession | null> {
  const session = await findSignedSession(req, origin, auth.signer, Date.now());
  if (session === null || !await permitsAccount(auth, session.accountId)) return null;
  return await env.OWNER.get(env.OWNER.idFromName(session.accountId)).isSessionEnded(session.ref, session.issuedAtMs) ? null : session;
}

export async function endOwnerSession(req: Request, origin: string, auth: OwnerAuth, env: Env): Promise<void> {
  const nowMs = Date.now();
  const session = await findSignedSession(req, origin, auth.signer, nowMs);
  if (session !== null) await env.OWNER.get(env.OWNER.idFromName(session.accountId)).endSession(session.ref, session.expiresAtMs, nowMs);
}

export function isAccountBlocked(env: Env, { accountId, issuedAtMs }: RelaySession): Promise<boolean> {
  return Promise.resolve(env.OWNER.get(env.OWNER.idFromName(accountId)).isBlocked(issuedAtMs));
}

async function permitsAccount(auth: OwnerAuth, accountId: string): Promise<boolean> {
  switch (auth.kind) {
    case "clerk": return true;
    case "oidc": return permitsOidcAccount(auth.config, accountId);
    case "key":
    case "none": return auth.key.owner.accountId === accountId;
  }
}

export async function canEnrolOwner(env: Env, accountId: string): Promise<boolean> {
  const auth = parseOwnerAuth(env);
  if (!auth || !await permitsAccount(auth, accountId)) return false;
  return auth.kind !== "clerk" || !await env.OWNER.get(env.OWNER.idFromName(accountId)).isBlocked();
}
