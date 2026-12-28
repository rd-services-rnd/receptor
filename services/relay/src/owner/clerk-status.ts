import { isJsonObject } from "../shared/logic.ts";

export type ClerkState = "active" | "banned" | "deleted";
export type ClerkStatus = { state: ClerkState; timestamp: number; pending: boolean; revokedAt: number };

export function parseClerkStatus(value: unknown): ClerkStatus {
  if (value === undefined) return { state: "active", timestamp: 0, pending: false, revokedAt: 0 };
  if (isJsonObject(value)) {
    const { state, timestamp, pending, revokedAt } = value;
    if ((state === "active" || state === "banned" || state === "deleted") && typeof pending === "boolean" &&
        typeof timestamp === "number" && Number.isSafeInteger(timestamp) && typeof revokedAt === "number" && Number.isSafeInteger(revokedAt)) {
      return { state, timestamp, pending, revokedAt };
    }
  }
  throw new Error("Unreadable account status");
}
