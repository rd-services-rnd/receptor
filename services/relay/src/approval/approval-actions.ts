import { toPhoneName } from "../owner/owner-devices.ts";
import { sha256Hex } from "../shared/logic.ts";
import { issueSetCode } from "../sets/set-oauth.ts";
import { redeemPhone, sealForSignIns } from "../sets/set-phone.ts";
import { seal } from "../sets/set-seal.ts";
import { toApproved, toAsking, toChosen, toFailed, toRedeeming, toWaiting } from "./approval-flow.ts";
import { APPROVAL_TIMEOUT_MS, type ApprovalReason } from "./approval-reason.ts";
import { type ApprovalRequest, createFreshSecrets, listApprovedIds, type OpenApproval, reopenApproval, saveFlow } from "./approval-session.ts";
import { buildProfile, canChoose } from "./approval-start.ts";
import { type AgentRequest, buildAgentCallback, parsePhoneCallback } from "./authorize-query.ts";
import { canApprove } from "./choosable-phones.ts";
import type { PhoneAnswer } from "./phone-answer.ts";
import { askPhone, checkWithPhone, type PhoneAsker } from "./phone-approval.ts";
import { buildCodeFields, landPhone } from "./phone-landing.ts";
import { CODE_LIFETIME_MS, sealQuestion } from "./unattended-approval.ts";

export type ApprovalOutcome =
  | { kind: "step"; approval: OpenApproval; isPhoneOffline?: boolean }
  | { kind: "approved"; agent: AgentRequest; callback: string }
  | { kind: "left"; agentId: string }
  | { kind: "moved" }
  | { kind: "ended" };

const ENDED: ApprovalOutcome = { kind: "ended" };
const MOVED: ApprovalOutcome = { kind: "moved" };

interface FoundPhone {
  name: string;
  isConnected: boolean;
}

export async function choosePhones(request: ApprovalRequest, approval: OpenApproval, chosen: string[]): Promise<ApprovalOutcome> {
  if (approval.sender === null || approval.step.kind !== "choose") return ENDED;
  const free = request.phones.filter((id) => !approval.memberIds.includes(id));
  if (!await canChoose(request, free, chosen)) return ENDED;
  return askNextPhone(request, await saveFlow(request, approval, toChosen(approval.flow, createFreshSecrets(), chosen)));
}

export async function askNextPhone(request: ApprovalRequest, approval: OpenApproval | null): Promise<ApprovalOutcome> {
  if (approval === null) return MOVED;
  const { step, flow, memberIds, expiresAtMs } = approval;
  if (step.kind !== "ask") return { kind: "step", approval };
  if (!request.phones.includes(step.phoneId) || memberIds.includes(step.phoneId)) return ENDED;
  const asking = await saveFlow(request, approval, toAsking(flow, createFreshSecrets(), step.phoneId));
  if (asking === null) return MOVED;
  const phone = await findPhone(request, step.phoneId);
  if (!phone) return fail(request, asking, "offline");
  if (!await canApprove(request.env, request.session.accountId, step.phoneId, { allowWake: true })) return fail(request, asking, phone.isConnected ? "update_needed" : "offline");
  const deadlineMs = Math.min(expiresAtMs, Date.now() + APPROVAL_TIMEOUT_MS);
  const connectionRef = flow.joining && await findConnectionRef(approval, step.phoneId);
  await saveQuestion(request, asking, null, deadlineMs);
  const answer = await askPhone(toAsker(request), asking.flow, { connectionRef, id: asking.flow.nonce, name: phone.name, ttlMs: deadlineMs - Date.now() });
  if (answer.kind === "waiting") return waitForPhone(request, asking, answer, deadlineMs);
  if (answer.kind === "unreachable") return fail(request, asking, "no_receipt");
  return recordAnswer(request, asking, answer, deadlineMs, "no_receipt");
}

async function waitForPhone(request: ApprovalRequest, asking: OpenApproval, { pending, matchNumber }: Extract<PhoneAnswer, { kind: "waiting" }>, deadlineMs: number): Promise<ApprovalOutcome> {
  if (Date.now() >= deadlineMs) return fail(request, asking, "expired");
  await saveQuestion(request, asking, pending, deadlineMs);
  const waiting = await saveFlow(request, asking, toWaiting(asking.flow, { pending, deadlineMs, ...(matchNumber !== null && { matchNumber }) }));
  return waiting === null ? MOVED : { kind: "step", approval: waiting };
}

async function saveQuestion({ secret, origin }: ApprovalRequest, { id, set, flow }: OpenApproval, pending: string | null, deadlineMs: number): Promise<void> {
  if (flow.joining === undefined) return;
  const { query, verifier, nonce, phoneId, joining } = flow;
  const sealed = pending === null ? null : await sealQuestion(secret, id, { query, verifier, joining, pending, origin });
  await set.saveQuestion({ nonce, phoneId, endsAtMs: deadlineMs + CODE_LIFETIME_MS, sealed });
}

function toAsker({ env, origin, session: { accountId } }: ApprovalRequest): PhoneAsker {
  return { env, origin, account: accountId };
}

export async function checkPhone(request: ApprovalRequest, approval: OpenApproval): Promise<ApprovalOutcome> {
  const { step, flow } = approval;
  if (step.kind !== "wait") return { kind: "step", approval };
  const { phoneId, receipt: { pending, deadlineMs } } = step;
  if (approval.memberIds.includes(phoneId)) return moveOn(request, await saveFlow(request, approval, toApproved(flow, createFreshSecrets(), false)));
  if (Date.now() >= deadlineMs) return fail(request, approval, "expired");
  if (!request.phones.includes(phoneId)) return fail(request, approval, "offline");
  if (flow.isRedeeming) return { kind: "step", approval };
  if (!(await findPhone(request, phoneId))?.isConnected) return { kind: "step", approval, isPhoneOffline: true };
  const answer = await checkWithPhone(toAsker(request), phoneId, pending);
  if (Date.now() >= deadlineMs) return fail(request, approval, "expired");
  if (answer.kind === "unreachable") return { kind: "step", approval };
  if (answer.kind !== "waiting") return recordAnswer(request, approval, answer, deadlineMs, "expired");
  return answer.pending === pending ? { kind: "step", approval: withMatchNumber(approval, answer.matchNumber) } : fail(request, approval, "invalid_reply");
}

function withMatchNumber(approval: OpenApproval, matchNumber: string | null): OpenApproval {
  if (approval.step.kind !== "wait" || matchNumber === null) return approval;
  return { ...approval, step: { ...approval.step, receipt: { ...approval.step.receipt, matchNumber } } };
}

async function recordAnswer(request: ApprovalRequest, approval: OpenApproval, answer: Exclude<PhoneAnswer, { kind: "waiting" | "unreachable" }>, deadlineMs: number, unexplained: ApprovalReason): Promise<ApprovalOutcome> {
  const { set, flow: { nonce, joining } } = approval;
  if (answer.kind === "refused") {
    if (answer.reason !== "over_limit") await set.dropQuestion(nonce);
    return fail(request, approval, answer.reason ?? unexplained);
  }
  if (answer.kind === "unreadable") return fail(request, approval, "invalid_reply");
  const callback = parsePhoneCallback(answer.location, approval.agent, nonce, request.origin);
  if (callback.kind !== "code") await set.dropQuestion(nonce);
  if (callback.kind === "declined") return fail(request, approval, "declined");
  if (callback.kind === "unusable") return fail(request, approval, "invalid_reply");
  if (joining !== undefined) return redeemJoin(request, approval, joining, callback.code);
  const redeeming = await saveFlow(request, approval, toRedeeming(approval.flow));
  if (redeeming === null) return { kind: "step", approval };
  return redeem(request, redeeming, callback.code, deadlineMs);
}

async function redeemJoin(request: ApprovalRequest, approval: OpenApproval, joining: string, code: string): Promise<ApprovalOutcome> {
  const { env, origin, session: { accountId } } = request;
  const { id, set, memberIds, flow, agent } = approval;
  const { phoneId, nonce, verifier } = flow;
  const landing = await landPhone(env, set, { id, account: accountId, origin, phoneId, nonce, verifier, joining, code, agent });
  switch (landing) {
    case "claimed":
    case "not_sent": return { kind: "step", approval };
    case "refused": return fail(request, approval, "invalid_reply");
    case "abandoned": return ENDED;
    case "landed": {
      const landed = { ...approval, memberIds: [...memberIds, phoneId] };
      return moveOn(request, await saveFlow(request, landed, toApproved(flow, createFreshSecrets(), false)));
    }
  }
}

async function redeem(request: ApprovalRequest, approval: OpenApproval, code: string, deadlineMs: number): Promise<ApprovalOutcome> {
  const { env, origin, session: { accountId } } = request;
  const { id, key, set, flow, agent, sender } = approval;
  const { phoneId } = flow;
  const address = { id, account: accountId, phoneId, origin };
  const issued = await redeemPhone(env, address, agent.clientId, buildCodeFields(code, flow.verifier, agent));
  if (typeof issued === "string") return fail(request, approval, "invalid_reply");
  const phone = await findPhone(request, phoneId);
  if (phone === null || !await canApprove(env, accountId, phoneId)) {
    await set.signOutAbandoned(phoneId, issued.connectionRef);
    return fail(request, approval, "invalid_reply");
  }
  const next = toApproved(flow, createFreshSecrets(), sender !== null);
  const isMoreToAdd = sender !== null && (next.selection?.length ?? 0) > 0;
  const stored = await seal(key, id, next);
  const issue = await sealForSignIns(address, issued, await set.listRecipients(phoneId, null), key);
  const isStillLinked = (await env.OWNER.get(env.OWNER.idFromName(accountId)).listPhones()).includes(phoneId);
  if (!isStillLinked || !await set.approve(accountId, approval.stored, stored, { phoneId, name: phone.name }, issue, deadlineMs, isMoreToAdd)) {
    await set.signOutAbandoned(phoneId, issued.connectionRef);
    return ENDED;
  }
  if (sender !== null && !isMoreToAdd) return { kind: "left", agentId: id };
  return moveOn(request, reopenApproval(approval, next, stored, [...approval.memberIds, phoneId]));
}

async function moveOn(request: ApprovalRequest, approval: OpenApproval | null): Promise<ApprovalOutcome> {
  return approval?.step.kind === "finish" ? { kind: "step", approval } : askNextPhone(request, approval);
}

export function finishWhenApproved(request: ApprovalRequest, outcome: ApprovalOutcome): Promise<ApprovalOutcome> | ApprovalOutcome {
  return outcome.kind === "step" && outcome.approval.step.kind === "finish" ? finishSignIn(request, outcome.approval) : outcome;
}

async function fail(request: ApprovalRequest, approval: OpenApproval, reason: ApprovalReason): Promise<ApprovalOutcome> {
  const failed = await saveFlow(request, approval, toFailed(approval.flow, createFreshSecrets(), reason));
  return failed === null ? MOVED : { kind: "step", approval: failed };
}

async function findPhone({ env, session: { accountId } }: ApprovalRequest, phoneId: string): Promise<FoundPhone | null> {
  const status = await env.PHONE.get(env.PHONE.idFromName(phoneId)).findPhoneStatus(accountId, true);
  return status && { name: toPhoneName(phoneId, status.deviceName), isConnected: status.isConnected };
}

async function findConnectionRef({ set }: OpenApproval, phoneId: string): Promise<string | undefined> {
  return (await set.roster())?.members.find((member) => member.phoneId === phoneId)?.connectionRef;
}

export async function finishSignIn(request: ApprovalRequest, approval: OpenApproval): Promise<ApprovalOutcome> {
  const { secret, origin, session: { accountId } } = request;
  const { id, key, set, sender, flow: { joining }, stored, agent } = approval;
  if (sender !== null || agent.codeChallenge === null || listApprovedIds(approval).length === 0) return ENDED;
  const code = await issueSetCode(secret, origin, { id, key, clientHash: await sha256Hex(agent.clientId) }, agent.redirect, agent.codeChallenge);
  const hash = await sha256Hex(code);
  const isFinished = joining === undefined
    ? await set.finish(accountId, stored, hash, await buildProfile(request, { id, key }, agent))
    : await set.finishJoin(accountId, stored, joining, hash);
  return isFinished ? { kind: "approved", agent, callback: buildAgentCallback(agent, code, origin) } : MOVED;
}

export async function cancelAddition({ session: { accountId } }: ApprovalRequest, { id, set, sender, stored }: OpenApproval): Promise<ApprovalOutcome> {
  if (sender === null) return ENDED;
  return await set.cancelAddition(accountId, stored) ? { kind: "left", agentId: id } : MOVED;
}
