import { SIGN_IN_ID } from "../sets/set-sign-ins.ts";
import { ID_RE, isJsonObject } from "../shared/logic.ts";
import { type ApprovalReason, isApprovalReason } from "./approval-reason.ts";

const EARLIER_NONCES_MAX = 8;

export interface ApprovalReceipt {
  pending: string;
  deadlineMs: number;
  matchNumber?: string;
}

export interface ApprovalFailure {
  phoneId: string;
  reason: ApprovalReason;
}

export interface ApprovalFlow {
  query: string;
  nonce: string;
  verifier: string;
  phoneId: string;
  selection?: string[];
  joining?: string;
  receipt?: ApprovalReceipt;
  isRedeeming?: boolean;
  failure?: ApprovalFailure;
  earlierNonces?: string[];
}

export type FreshSecrets = Pick<ApprovalFlow, "nonce" | "verifier">;

export type ApprovalStep =
  | { kind: "choose" }
  | { kind: "ask"; phoneId: string; failure: ApprovalFailure | null }
  | { kind: "wait"; phoneId: string; receipt: ApprovalReceipt }
  | { kind: "finish" };

export function parseApprovalFlow(value: Record<string, unknown>): ApprovalFlow | null {
  const { query, nonce, verifier, phoneId } = value;
  if (typeof query !== "string" || typeof nonce !== "string" || typeof verifier !== "string" || typeof phoneId !== "string") return null;
  const selection = parseOptional(value.selection, (ids) => isTextList(ids) && ids.every((id) => ID_RE.test(id)) ? ids : undefined);
  const joining = parseOptional(value.joining, (id) => typeof id === "string" && SIGN_IN_ID.test(id) ? id : undefined);
  const receipt = parseOptional(value.receipt, parseReceipt);
  const failure = parseOptional(value.failure, parseFailure);
  const earlierNonces = parseOptional(value.earlierNonces, (nonces) => isTextList(nonces) ? nonces : undefined);
  if (selection === null || joining === null || receipt === null || failure === null || earlierNonces === null) return null;
  return { query, nonce, verifier, phoneId, selection, joining, receipt, failure, earlierNonces, isRedeeming: value.isRedeeming === true };
}

function parseOptional<T>(value: unknown, parse: (value: unknown) => T | undefined): T | undefined | null {
  return value === undefined ? undefined : parse(value) ?? null;
}

function isTextList(value: unknown): value is string[] {
  return Array.isArray(value) && value.every((each) => typeof each === "string");
}

function parseReceipt(value: unknown): ApprovalReceipt | undefined {
  if (!isJsonObject(value) || typeof value.pending !== "string" || typeof value.deadlineMs !== "number") return undefined;
  const { pending, deadlineMs, matchNumber } = value;
  return { pending, deadlineMs, ...(typeof matchNumber === "string" && { matchNumber }) };
}

function parseFailure(value: unknown): ApprovalFailure | undefined {
  return isJsonObject(value) && typeof value.phoneId === "string" && isApprovalReason(value.reason) ? { phoneId: value.phoneId, reason: value.reason } : undefined;
}

export function toApprovalStep(flow: ApprovalFlow, approvedCount: number, isAdding: boolean): ApprovalStep {
  if (flow.selection === undefined) return { kind: "choose" };
  if (flow.phoneId !== "" && flow.receipt !== undefined) return { kind: "wait", phoneId: flow.phoneId, receipt: flow.receipt };
  const phoneId = flow.selection[isAdding ? 0 : approvedCount];
  return phoneId === undefined ? { kind: "finish" } : { kind: "ask", phoneId, failure: flow.failure ?? null };
}

export function buildFlow(query: string, fresh: FreshSecrets, selection?: string[], joining?: string): ApprovalFlow {
  return { query, ...fresh, phoneId: "", selection, joining };
}

function toNextNonce({ query, selection, joining, nonce, earlierNonces = [] }: ApprovalFlow, fresh: FreshSecrets): ApprovalFlow {
  return { ...buildFlow(query, fresh, selection, joining), earlierNonces: [...earlierNonces, nonce].slice(-EARLIER_NONCES_MAX) };
}

export function toChosen(flow: ApprovalFlow, fresh: FreshSecrets, selection: string[]): ApprovalFlow {
  return { ...toNextNonce(flow, fresh), selection };
}

export function toAsking(flow: ApprovalFlow, fresh: FreshSecrets, phoneId: string): ApprovalFlow {
  return { ...toNextNonce(flow, fresh), phoneId };
}

export function toWaiting(flow: ApprovalFlow, receipt: ApprovalReceipt): ApprovalFlow {
  return { ...flow, receipt };
}

export function toRedeeming(flow: ApprovalFlow): ApprovalFlow {
  return { ...flow, isRedeeming: true };
}

export function toFailed(flow: ApprovalFlow, fresh: FreshSecrets, reason: ApprovalReason): ApprovalFlow {
  return { ...toNextNonce(flow, fresh), failure: { phoneId: flow.phoneId, reason } };
}

export function toApproved(flow: ApprovalFlow, fresh: FreshSecrets, isAdding: boolean): ApprovalFlow {
  const next = toNextNonce(flow, fresh);
  return isAdding ? { ...next, selection: next.selection?.slice(1) } : next;
}
