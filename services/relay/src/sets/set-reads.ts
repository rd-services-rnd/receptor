import { ID_RE, isJsonObject, randomHex } from "../shared/logic.ts";
import { isHandle, type Member } from "./set-members.ts";

export const SET_REQUEST_LIMIT_MS = 5 * 60_000;
const CALL_ID_BYTES = 16;
const MAX_RUNNING = 128;

interface Read {
  id: string;
  device: string;
  phoneId: string;
}

interface Call extends Read {
  deadlineMs: number;
  delivered: string | null;
}

export interface Reads {
  latest?: Read;
  running: Call[];
  pending: Record<string, Read>;
}

function isRead(value: unknown): value is Read {
  return isJsonObject(value) && typeof value.id === "string" && typeof value.phoneId === "string" && ID_RE.test(value.phoneId)
    && isHandle(value.device);
}

export function parseReads(value: unknown): Reads {
  if (!isJsonObject(value) || !Array.isArray(value.running) || !isJsonObject(value.pending)
    || (value.latest !== undefined && !isRead(value.latest))
    || !value.running.every(call => isJsonObject(call) && Number.isSafeInteger(call.deadlineMs)
      && (call.delivered === null || typeof call.delivered === "string") && isRead(call))
    || !Object.entries(value.pending).every(([key, read]) => ID_RE.test(key) && isRead(read))) {
    throw new Error("Unreadable device reads");
  }
  return { ...(isRead(value.latest) && { latest: value.latest }), running: value.running as Call[], pending: value.pending as Record<string, Read> };
}

export function carryLatestRead(reads: Reads, phoneId: string): Reads {
  return reads.latest === undefined ? reads : { ...reads, pending: { ...reads.pending, [phoneId]: reads.latest } };
}

export function endCall(reads: Reads, members: Member[], id: string, reported: boolean | null): void {
  const index = reads.running.findIndex(c => c.id === id);
  if (index < 0) return;
  const [call] = reads.running.splice(index, 1);
  if (reported !== null && call.delivered === reads.pending[call.phoneId]?.id) delete reads.pending[call.phoneId];
  if (reported === false) return;
  reads.latest = { id, device: call.device, phoneId: call.phoneId };
  for (const member of members) {
    if (member.phoneId !== call.phoneId) reads.pending[member.phoneId] = reads.latest;
  }
}

export function beginCall(reads: Reads, members: Member[], member: Member, nowMs: number) {
  for (const call of [...reads.running]) {
    if (call.deadlineMs <= nowMs) endCall(reads, members, call.id, null);
  }
  if (reads.running.length >= MAX_RUNNING) return null;
  const source = reads.pending[member.phoneId] ?? reads.running.find(c => c.phoneId !== member.phoneId);
  const id = randomHex(CALL_ID_BYTES);
  reads.running.push({ phoneId: member.phoneId, device: member.device, id, delivered: reads.pending[member.phoneId]?.id ?? null, deadlineMs: nowMs + SET_REQUEST_LIMIT_MS });
  return { id, source: source?.device ?? null };
}
