import { type PhoneLinkChoice, parsePhoneLinkChoice } from "./account-phones.ts";
import { isJsonObject } from "../shared/logic.ts";
import { ACCOUNT_ID } from "./owner-session.ts";

export const ENROL_GRANT_TTL_MINUTES = 10;
export const ENROL_GRANT_TTL_MS = ENROL_GRANT_TTL_MINUTES * 60_000;
export const ENROL_GRANT_SECRET_BYTES = 32;

export enum EnrolRefusal {
  SignInAgain = "sign_in_again",
}
const ENROL_APP_ADDRESS = "app.receptor.broker://enrol";
const ENROL_KIND = "gateway";
const JOINS_AGENTS_PARAM = "joinsAgents";

const CHALLENGE = /^[A-Za-z0-9_-]{43}$/;
const VERIFIER = /^[A-Za-z0-9._~-]{43,128}$/;
const GRANT_SECRET = new RegExp(`^[0-9a-f]{${ENROL_GRANT_SECRET_BYTES * 2}}$`);

export interface EnrolGrant {
  accountId: string;
  secret: string;
  verifier: string;
  joinsAgents: boolean;
}

export interface StoredEnrolGrant {
  secretHash: string;
  challenge: string;
  expiresAtMs: number;
  linkChoice: PhoneLinkChoice;
}

export function parseEnrolChallenge(value: string | null): string | null {
  return value !== null && CHALLENGE.test(value) ? value : null;
}

export function asksInApp(query: URLSearchParams): boolean {
  return query.get(JOINS_AGENTS_PARAM) === "true";
}

export function isGatewayEnrolment(body: unknown): boolean {
  return isJsonObject(body) && body.kind === ENROL_KIND;
}

export function parseEnrolGrant(body: unknown): EnrolGrant | null {
  if (!isJsonObject(body)) return null;
  const { kind, grant, verifier } = body;
  if (kind !== ENROL_KIND || typeof grant !== "string" || typeof verifier !== "string" || !VERIFIER.test(verifier)) return null;
  const [accountId, secret, ...rest] = grant.split(".");
  if (rest.length > 0 || secret === undefined || !ACCOUNT_ID.test(accountId) || !GRANT_SECRET.test(secret)) return null;
  return { accountId, secret, verifier, joinsAgents: body.joinsAgents === true };
}

export function parseStoredEnrolGrant(value: unknown): StoredEnrolGrant | null {
  if (!isJsonObject(value)) return null;
  const { secretHash, challenge, expiresAtMs } = value;
  const linkChoice = parseStoredLinkChoice(value.linkChoice);
  return typeof secretHash === "string" && typeof challenge === "string" && typeof expiresAtMs === "number" && linkChoice !== null
    ? { secretHash, challenge, expiresAtMs, linkChoice }
    : null;
}

function parseStoredLinkChoice(value: unknown): PhoneLinkChoice | null {
  if (!isJsonObject(value)) return null;
  if (value.kind === "add") return { kind: "add" };
  return value.kind === "replace" && typeof value.phoneId === "string" ? parsePhoneLinkChoice(value.phoneId) : null;
}

export function buildEnrolGrant(accountId: string, secret: string): string {
  return `${accountId}.${secret}`;
}

export function buildEnrolAppAddress(grant: string, account: string, signature: string): string {
  return `${ENROL_APP_ADDRESS}?enrolGrant=${encodeURIComponent(grant)}&account=${encodeURIComponent(account)}&signature=${signature}`;
}
