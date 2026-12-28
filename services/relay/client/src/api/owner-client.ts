import { ApiError } from "../../../src/api/owner-api.ts";
import { isJsonObject } from "../../../src/shared/json-object.ts";
import type { OwnerCommands } from "./owner-commands.ts";

const READ_TIMEOUT_MS = 45_000;
const COMMAND_TIMEOUT_MS = 60_000;
const SIGNED_OUT_STATUS = 401;
const SIGN_IN_PATH = "/signin";
const SIGN_OUT_PATH = "/signout";
const AFTER_SIGN_OUT_PATH = "/signin?next=%2F";
const JSON_TYPE = "application/json";

export type Answer<T> =
  | { kind: "answered"; value: T }
  | { kind: "refused"; error: ApiError }
  | { kind: "unreachable" };

export function toSignInPath(pathname: string): string {
  return `${SIGN_IN_PATH}?${new URLSearchParams({ next: pathname })}`;
}

function leaveToSignIn(): Promise<never> {
  location.replace(toSignInPath(location.pathname));
  return new Promise(() => {});
}

function parseError(body: unknown): ApiError | null {
  return isJsonObject(body) ? Object.values(ApiError).find((error) => error === body.error) ?? null : null;
}

async function readJson(res: Response): Promise<unknown> {
  try {
    return await res.json();
  } catch {
    console.warn("Reply unreadable");
    return null;
  }
}

async function ask<T extends object>(path: string, init: RequestInit): Promise<Answer<T>> {
  let res: Response;
  try {
    res = await fetch(path, { ...init, credentials: "same-origin", redirect: "error" });
  } catch {
    console.warn("Request failed");
    return { kind: "unreachable" };
  }
  if (res.status === SIGNED_OUT_STATUS) return leaveToSignIn();
  const body = await readJson(res);
  if (res.ok) return isJsonObject(body) ? { kind: "answered", value: body as T } : { kind: "unreachable" };
  const error = parseError(body);
  return error === null ? { kind: "unreachable" } : { kind: "refused", error };
}

export function getFromRelay<T extends object>(path: string): Promise<Answer<T>> {
  return ask<T>(path, { headers: { accept: JSON_TYPE }, signal: AbortSignal.timeout(READ_TIMEOUT_MS) });
}

export function sendCommand<P extends keyof OwnerCommands>(path: P, request: OwnerCommands[P]["request"]): Promise<Answer<OwnerCommands[P]["reply"]>> {
  return ask(path, {
    method: "POST", headers: { accept: JSON_TYPE, "content-type": JSON_TYPE }, body: JSON.stringify(request), signal: AbortSignal.timeout(COMMAND_TIMEOUT_MS),
  });
}

export async function signOut(): Promise<boolean> {
  try {
    const res = await fetch(SIGN_OUT_PATH, { method: "POST", credentials: "same-origin", redirect: "error" });
    if (!res.ok && res.status !== SIGNED_OUT_STATUS) return false;
    const body = await res.json().catch(() => null);
    location.assign(isJsonObject(body) && typeof body.next === "string" ? body.next : AFTER_SIGN_OUT_PATH);
    return true;
  } catch {
    console.warn("Sign out failed");
    return false;
  }
}
