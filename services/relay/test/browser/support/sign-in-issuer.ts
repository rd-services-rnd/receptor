import { createHmac, generateKeyPairSync, sign } from "node:crypto";
import { readTestClockMs } from "./clock.ts";
import { CLERK, GATEWAY } from "./hosts.ts";

const keys = generateKeyPairSync("rsa", { modulusLength: 2048 });
const KEY_ID = "test-key";
const SESSION_MS = 12 * 60 * 60_000;

export function buildJwks(): object {
  return { keys: [{ ...keys.publicKey.export({ format: "jwk" }), kid: KEY_ID, alg: "RS256", use: "sig" }] };
}

function encode(value: unknown): string {
  return Buffer.from(JSON.stringify(value)).toString("base64url");
}

function signToken(claims: Record<string, unknown>): string {
  const input = `${encode({ alg: "RS256", typ: "JWT", kid: KEY_ID })}.${encode(claims)}`;
  return `${input}.${sign("RSA-SHA256", Buffer.from(input), keys.privateKey).toString("base64url")}`;
}

export function signClerkToken(subject: string, email: string): string {
  const now = Math.floor(readTestClockMs() / 1000);
  return signToken({ iss: CLERK, sub: subject, azp: GATEWAY, iat: now, nbf: now - 5, exp: now + 60, email });
}

export function signRelaySession(accountId: string, accountLabel: string, routeKey: string): string {
  const issuedAtMs = readTestClockMs();
  const payload = encode({ accountId, accountLabel, issuedAtMs, expiresAtMs: issuedAtMs + SESSION_MS });
  const signed = ["relay-session", "2", GATEWAY, JSON.stringify(["clerk", CLERK]), payload].join("\n");
  return `2.${payload}.${createHmac("sha256", routeKey).update(signed).digest("hex")}`;
}
