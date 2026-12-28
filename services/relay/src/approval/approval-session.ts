import { findCookie } from "../owner/owner-session.ts";
import type { SignedInRequest } from "../owner/owner-request.ts";
import { randomHex } from "../shared/logic.ts";
import { SET_ID, SET_KEY } from "../sets/set-oauth.ts";
import { setObject } from "../sets/set-object.ts";
import { createSetKey, openSeal, seal } from "../sets/set-seal.ts";
import { type ApprovalFlow, type ApprovalStep, type FreshSecrets, parseApprovalFlow, toApprovalStep } from "./approval-flow.ts";
import { type AgentRequest, parseAgentRequest } from "./authorize-query.ts";

const COOKIE = "__Host-receptor-set";
const NONCE_BYTES = 16;

export interface ApprovalRequest extends SignedInRequest {
  secret: string;
  phones: string[];
}

export interface ApprovalAccess {
  id: string;
  key: string;
  sender: string | null;
  expiresAtMs: number;
}

export interface OpenApproval extends ApprovalAccess {
  set: ReturnType<typeof setObject>;
  stored: string;
  flow: ApprovalFlow;
  agent: AgentRequest;
  memberIds: string[];
  step: ApprovalStep;
}

export function createFreshSecrets(): FreshSecrets {
  return { nonce: randomHex(NONCE_BYTES), verifier: createSetKey() };
}

function toCookie(value: string, seconds: number): string {
  return `${COOKIE}=${value}; Path=/; HttpOnly; Secure; SameSite=Lax; Max-Age=${seconds}`;
}

export const ENDED_COOKIE = toCookie("", 0);

export async function buildAccessCookie({ secret, origin }: ApprovalRequest, access: Omit<ApprovalAccess, "expiresAtMs">, seconds: number): Promise<string> {
  return toCookie(await seal(secret, origin + COOKIE, { ...access, expiresAtMs: Date.now() + seconds * 1000 }), seconds);
}

async function findAccess({ req, secret, origin }: ApprovalRequest): Promise<ApprovalAccess | null> {
  const cookie = findCookie(req.headers.get("Cookie"), COOKIE);
  const opened = cookie && await openSeal(secret, origin + COOKIE, cookie);
  if (!opened) return null;
  const { id, key, sender, expiresAtMs } = opened;
  if (typeof id !== "string" || !SET_ID.test(id) || typeof key !== "string" || !SET_KEY.test(key)) return null;
  if (typeof expiresAtMs !== "number" || Date.now() >= expiresAtMs) return null;
  return { id, key, sender: typeof sender === "string" ? sender : null, expiresAtMs };
}

export async function findOpenApproval(request: ApprovalRequest): Promise<OpenApproval | null> {
  const access = await findAccess(request);
  if (access === null) return null;
  const { env, origin, session: { accountId } } = request;
  const set = setObject(env, access.id);
  const stored = await set.findFlow(accountId);
  const opened = stored !== null && await openSeal(access.key, access.id, stored);
  const flow = opened ? parseApprovalFlow(opened) : null;
  const agent = flow && parseAgentRequest(new URLSearchParams(flow.query), origin);
  if (stored === null || flow === null || agent === null) return null;
  const memberIds = await set.listPhoneIds(accountId, flow.joining ?? null);
  return buildOpenApproval({ ...access, set, stored, flow, agent, memberIds });
}

function buildOpenApproval(approval: Omit<OpenApproval, "step">): OpenApproval {
  return { ...approval, step: toApprovalStep(approval.flow, listApprovedIds(approval).length, approval.sender !== null) };
}

export function listApprovedIds({ memberIds, sender }: Pick<OpenApproval, "memberIds" | "sender">): string[] {
  return sender === null ? memberIds : [];
}

export async function saveFlow({ session: { accountId } }: ApprovalRequest, approval: OpenApproval, flow: ApprovalFlow): Promise<OpenApproval | null> {
  const stored = await seal(approval.key, approval.id, flow);
  return await approval.set.advance(accountId, approval.stored, stored) ? reopenApproval(approval, flow, stored) : null;
}

export function reopenApproval(approval: OpenApproval, flow: ApprovalFlow, stored: string, memberIds: string[] = approval.memberIds): OpenApproval {
  return buildOpenApproval({ ...approval, flow, stored, memberIds });
}
