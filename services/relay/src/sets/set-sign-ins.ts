import { isJsonObject } from "../shared/logic.ts";
import { GRANT_LIFETIME_MS } from "./set-record.ts";

export const SIGN_INS_MAX = 10;
export const UNFINISHED_SIGN_IN_ID = "";
export const SIGN_IN_ID = /^[A-Za-z0-9_-]{87}$/;

export enum SignInStage {
  Approving = "approving",
  Approved = "approved",
  SignedIn = "signed_in",
}

export interface Profile {
  generation: string;
  publicKey: string;
  locked: string;
  client: string;
}

export interface RenewalRetry {
  hash: string;
  sealed: string;
  accessHash: string;
  issuedMs: number;
}

export interface SignInTimes {
  signedInAtMs: number | null;
  lastUsedAtMs: number | null;
  endsAtMs: number | null;
}

export interface SignIn extends SignInTimes {
  id: string;
  profile: Profile;
  stage: SignInStage;
  grant: string | null;
  retry: RenewalRetry | null;
}

export function buildFirstSignIn(profile: Profile, grant: string): SignIn {
  return { id: profile.publicKey, profile, stage: SignInStage.SignedIn, grant, retry: null, signedInAtMs: null, lastUsedAtMs: null, endsAtMs: null };
}

export function buildJoiningSignIn(profile: Profile, endsAtMs: number): SignIn {
  return { id: profile.publicKey, profile, stage: SignInStage.Approving, grant: null, retry: null, signedInAtMs: null, lastUsedAtMs: null, endsAtMs };
}

export function isComplete({ stage }: SignIn): boolean {
  return stage === SignInStage.SignedIn;
}

export function isOver({ endsAtMs }: SignIn, nowMs: number): boolean {
  return endsAtMs !== null && nowMs >= endsAtMs;
}

export function toRenewed(signIn: SignIn, grant: string, retry: RenewalRetry | null, nowMs: number): SignIn {
  return { ...signIn, grant, retry, endsAtMs: nowMs + GRANT_LIFETIME_MS };
}

export function toCompleted(signIn: SignIn, grant: string, nowMs: number): SignIn {
  return { ...signIn, stage: SignInStage.SignedIn, grant, retry: null, signedInAtMs: nowMs, endsAtMs: nowMs + GRANT_LIFETIME_MS };
}

export function toUsed(signIn: SignIn, nowMs: number): SignIn {
  return { ...signIn, lastUsedAtMs: nowMs };
}

export function listOverLimit(signIns: readonly SignIn[], newest: SignIn): SignIn[] {
  const others = signIns.filter((signIn) => isComplete(signIn) && signIn.id !== newest.id);
  const leastUsedFirst = others.sort((a, b) => toLastUseMs(a) - toLastUseMs(b));
  return leastUsedFirst.slice(0, Math.max(0, others.length + 1 - SIGN_INS_MAX));
}

function toLastUseMs({ lastUsedAtMs, signedInAtMs }: SignIn): number {
  return Math.max(lastUsedAtMs ?? 0, signedInAtMs ?? 0);
}

export function parseSignIns(value: unknown): SignIn[] {
  if (!Array.isArray(value) || !value.every(isSignIn)) throw new Error("Unreadable agent sign-ins");
  return value;
}

function isSignIn(value: unknown): value is SignIn {
  return isJsonObject(value) && typeof value.id === "string" && SIGN_IN_ID.test(value.id) && areTimes(value) && isProfile(value.profile)
    && Object.values<unknown>(SignInStage).includes(value.stage) && isTextOrNull(value.grant) && (value.retry === null || isRenewalRetry(value.retry));
}

function isProfile(value: unknown): value is Profile {
  return isJsonObject(value) && [value.generation, value.publicKey, value.locked, value.client].every((text) => typeof text === "string");
}

function isRenewalRetry(value: unknown): value is RenewalRetry {
  return isJsonObject(value) && [value.hash, value.sealed, value.accessHash].every((text) => typeof text === "string") && Number.isSafeInteger(value.issuedMs);
}

function areTimes({ signedInAtMs, lastUsedAtMs, endsAtMs }: Record<string, unknown>): boolean {
  return [signedInAtMs, lastUsedAtMs, endsAtMs].every((time) => time === null || Number.isSafeInteger(time));
}

function isTextOrNull(value: unknown): value is string | null {
  return value === null || typeof value === "string";
}
