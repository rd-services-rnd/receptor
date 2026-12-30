import { parseJsonObject } from "../shared/json-object.ts";
import { PagePath, toAgentPath } from "../api/owner-api.ts";
import { findAppIdentity } from "../gateway/app-identity.ts";
import { AUTHORIZE_PATH, AUTHORIZE_WAIT_PATH, LINK_PATH } from "../gateway/gateway-path.ts";
import { toPhoneName } from "../owner/owner-devices.ts";
import { buildMessagePage } from "../owner/owner-pages.ts";
import type { SignedInRequest } from "../owner/owner-request.ts";
import { LINK_PHONE_LABEL, NO_PHONES_LINKED } from "../owner/phone-choice-pages.ts";
import { setObject } from "../sets/set-object.ts";
import { findSetSecret } from "../sets/set-seal.ts";
import { buildJsonReply, NO_STORE } from "../shared/json-reply.ts";
import { sha256Hex } from "../shared/logic.ts";
import { type ApprovalOutcome, askNextPhone, cancelAddition, checkPhone, choosePhones, finishSignIn, finishWhenApproved } from "./approval-actions.ts";
import { ApprovalAction, type ApprovalCheckReply, type ApprovalCheckRequest, ApprovalField } from "./approval-contract.ts";
import { type ApprovalPhone, buildCantConnectPage, buildChoicePage, buildEndedPage, buildReturnPage, buildStepPage, toSecondsLeft } from "./approval-pages.ts";
import { toReasonText } from "./approval-reason.ts";
import { type ApprovalRequest, ENDED_COOKIE, findOpenApproval, listApprovedIds, type OpenApproval } from "./approval-session.ts";
import { canChoose, startAddition, type StartedApproval, startSignIn } from "./approval-start.ts";
import { type AgentRequest, parseAuthorizeQuery } from "./authorize-query.ts";
import { type ChoosablePhone, listChoosablePhones } from "./choosable-phones.ts";
import { markSignInStart } from "./sign-in-start.ts";
import { findPagePlatform } from "./page-platform.ts";
import { findApprovalScript } from "../shared/client-files.ts";

const STEP_PARAM = "device_set";
const UNNAMED_APP = "An app";
const NOTHING_CHOSEN = "Choose at least one phone.";
const CHOICE_UNAVAILABLE = "A phone you chose went offline or needs an update. Choose again.";

type Serve = (request: ApprovalRequest) => Promise<Response>;

async function withPhones(request: SignedInRequest, serve: Serve): Promise<Response> {
  const { env, session: { accountId } } = request;
  const phones = await env.OWNER.get(env.OWNER.idFromName(accountId)).listPhones();
  if (phones.length === 0) return buildNoPhonePage();
  const secret = findSetSecret(env);
  if (secret === null) return buildMessagePage(503, "Sign-in isn't available", "Try again later.");
  return serve({ ...request, secret, phones });
}

function buildNoPhonePage(): Response {
  return buildMessagePage(409, NO_PHONES_LINKED, "", { href: LINK_PATH, label: LINK_PHONE_LABEL });
}

function toStepPath(nonce: string): string {
  return `${AUTHORIZE_WAIT_PATH}?${STEP_PARAM}=${nonce}`;
}

function redirectTo(location: string, cookie?: string): Response {
  const headers = new Headers({ Location: location, "Cache-Control": "no-store" });
  if (cookie !== undefined) headers.set("Set-Cookie", cookie);
  return new Response(null, { status: 303, headers });
}

async function findApp({ origin, routeKey }: SignedInRequest, { clientId, redirect }: AgentRequest) {
  const { name, host } = await findAppIdentity(clientId, redirect, { origin, routeKey });
  return { appName: name ?? host ?? UNNAMED_APP, appHost: host };
}

export function serveSignInChoice(request: SignedInRequest): Promise<Response> {
  return withPhones({ ...request, url: markSignInStart(request.req, request.url) }, (approvalRequest) => serveChoice(approvalRequest, 200, null));
}

async function serveChoice(request: ApprovalRequest, status: number, notice: string | null): Promise<Response> {
  const { env, url, origin, phones, session: { accountId } } = request;
  const agent = parseAuthorizeQuery(url.searchParams, origin);
  if (agent === null) return buildCantConnectPage();
  const choosable = await listChoosablePhones(env, accountId, phones, Date.now());
  if (choosable.length === 0) return buildNoPhonePage();
  return buildChoicePage(status, {
    ...await findApp(request, agent), script: await findApprovalScript(env, url), action: AUTHORIZE_PATH + url.search, phones: choosable, notice, adding: null,
    selectedIds: await listSelectedIds(request, agent, choosable),
  });
}

async function listSelectedIds({ env, session: { accountId } }: ApprovalRequest, { clientId }: AgentRequest, phones: ChoosablePhone[]): Promise<string[]> {
  const id = await env.OWNER.get(env.OWNER.idFromName(accountId)).findSetForSignIn(await sha256Hex(clientId));
  const roster = id === null ? null : await setObject(env, id).roster();
  if (roster?.account === accountId) return roster.members.map(({ phoneId }) => phoneId);
  const usable = phones.filter(({ canJoin }) => canJoin);
  return usable.length === 1 ? [usable[0].id] : [];
}

export function serveStartSignIn(request: SignedInRequest, fields: URLSearchParams): Promise<Response> {
  return withPhones(request, async (approvalRequest) => {
    const chosen = fields.getAll(ApprovalField.Phone);
    const agent = parseAuthorizeQuery(request.url.searchParams, request.origin);
    if (agent === null) return buildCantConnectPage();
    if (chosen.length === 0) return serveChoice(approvalRequest, 400, NOTHING_CHOSEN);
    if (!await canChoose(approvalRequest, approvalRequest.phones, chosen)) return serveChoice(approvalRequest, 400, CHOICE_UNAVAILABLE);
    const started = await startSignIn(approvalRequest, agent, chosen);
    return started === null ? buildCantConnectPage() : askFirstPhone(approvalRequest, started);
  });
}

async function askFirstPhone(request: ApprovalRequest, { nonce, cookie }: StartedApproval): Promise<Response> {
  const req = new Request(request.req.url, { headers: { Cookie: cookie } });
  const outcome = await finishWhenApproved(request, await askNextPhone(request, await findOpenApproval({ ...request, req })));
  const reply = await serveOutcome(request, outcome, nonce);
  if (outcome.kind === "step" || outcome.kind === "moved") reply.headers.append("Set-Cookie", cookie);
  return reply;
}

export function serveApprovalPage(request: SignedInRequest): Promise<Response> {
  return withPhones(request, async (approvalRequest) => {
    const approval = await findOpenApproval(approvalRequest);
    const nonce = request.url.searchParams.get(STEP_PARAM);
    if (approval === null || nonce === null) return serveEnded(request);
    const { flow } = approval;
    if (nonce !== flow.nonce) return flow.earlierNonces?.includes(nonce) ? redirectTo(toStepPath(flow.nonce)) : serveEnded(request);
    return serveStep(approvalRequest, approval);
  });
}

async function serveStep(request: ApprovalRequest, approval: OpenApproval): Promise<Response> {
  const { env, url, phones, session: { accountId } } = request;
  const { agent, flow, step, sender, memberIds } = approval;
  const app = await findApp(request, agent);
  const script = await findApprovalScript(env, url);
  if (step.kind === "choose") {
    const free = await listChoosablePhones(env, accountId, phones.filter((id) => !memberIds.includes(id)), Date.now());
    return buildChoicePage(200, { ...app, script, action: AUTHORIZE_WAIT_PATH, phones: free, selectedIds: [], notice: null, adding: { nonce: flow.nonce } });
  }
  const chosen = await Promise.all((flow.selection ?? []).map((id) => findPhone(request, id)));
  return buildStepPage({
    ...app, script, nonce: flow.nonce, step, phones: chosen, approvedIds: listApprovedIds(approval), isAdding: sender !== null,
    pagePlatform: findPagePlatform(request.req.headers), nowMs: Date.now(),
  });
}

async function findPhone({ env, session: { accountId } }: ApprovalRequest, id: string): Promise<ApprovalPhone> {
  const status = await env.PHONE.get(env.PHONE.idFromName(id)).findPhoneStatus(accountId, true);
  return { id, name: toPhoneName(id, status?.deviceName ?? null), platform: status?.platform };
}

function serveEnded({ isPage }: SignedInRequest): Response {
  return buildEndedPage(isPage(PagePath.Agents) ? PagePath.Agents : null);
}

export function serveApprovalAction(request: SignedInRequest, fields: URLSearchParams): Promise<Response> {
  return withPhones(request, async (approvalRequest) => {
    const nonce = fields.get(ApprovalField.Step) ?? "";
    return serveOutcome(approvalRequest, await finishWhenApproved(approvalRequest, await act(approvalRequest, nonce, fields)), nonce);
  });
}

async function act(request: ApprovalRequest, nonce: string, fields: URLSearchParams): Promise<ApprovalOutcome> {
  const approval = await findOpenApproval(request);
  if (approval === null) return { kind: "ended" };
  if (approval.flow.nonce !== nonce) return { kind: "moved" };
  switch (fields.get(ApprovalField.Action)) {
    case ApprovalAction.Choose: return choosePhones(request, approval, fields.getAll(ApprovalField.Phone));
    case ApprovalAction.Ask: return askNextPhone(request, approval);
    case ApprovalAction.Check: return checkPhone(request, approval);
    case ApprovalAction.Finish: return finishSignIn(request, approval);
    case ApprovalAction.Cancel: return cancelAddition(request, approval);
    default: return { kind: "ended" };
  }
}

async function serveOutcome(request: ApprovalRequest, outcome: ApprovalOutcome, nonce: string): Promise<Response> {
  const { env, url } = request;
  switch (outcome.kind) {
    case "step": return redirectTo(toStepPath(outcome.approval.flow.nonce));
    case "moved": return redirectTo(toStepPath(nonce));
    case "left": return redirectTo(toAgentPath(outcome.agentId), ENDED_COOKIE);
    case "ended": return serveEnded(request);
    case "approved": {
      const page = buildReturnPage((await findApp(request, outcome.agent)).appName, outcome.callback, outcome.agent.staysInBrowser, await findApprovalScript(env, url));
      page.headers.append("Set-Cookie", ENDED_COOKIE);
      return page;
    }
  }
}

export function parseApprovalCheck(body: string): ApprovalCheckRequest | null {
  const value = parseJsonObject(body, "Approval check unreadable");
  return typeof value?.step === "string" ? { step: value.step } : null;
}

export async function serveApprovalCheck(request: SignedInRequest, { step: nonce }: ApprovalCheckRequest): Promise<Response> {
  const { env, session: { accountId } } = request;
  const secret = findSetSecret(env);
  const phones = await env.OWNER.get(env.OWNER.idFromName(accountId)).listPhones();
  const approvalRequest = secret === null ? null : { ...request, secret, phones };
  const approval = approvalRequest && await findOpenApproval(approvalRequest);
  if (approvalRequest === null || approval === null || approval.flow.nonce !== nonce) return replyMoved(toStepPath(nonce));
  const outcome = await checkPhone(approvalRequest, approval);
  switch (outcome.kind) {
    case "step": return replyStep(approvalRequest, outcome, nonce);
    case "left": return replyMoved(toAgentPath(outcome.agentId), ENDED_COOKIE);
    case "approved":
    case "moved":
    case "ended": return replyMoved(toStepPath(nonce));
  }
}

async function replyStep(request: ApprovalRequest, { approval, isPhoneOffline }: Extract<ApprovalOutcome, { kind: "step" }>, nonce: string): Promise<Response> {
  const { step, flow } = approval;
  if (flow.nonce !== nonce || step.kind !== "wait") return replyMoved(toStepPath(flow.nonce));
  const { phoneId, receipt: { matchNumber = null, deadlineMs } } = step;
  const notice = isPhoneOffline ? toReasonText("offline", (await findPhone(request, phoneId)).name) : null;
  return replyCheck({ kind: "waiting", matchNumber, notice, secondsLeft: toSecondsLeft(deadlineMs, Date.now()) });
}

function replyMoved(location: string, cookie?: string): Response {
  return replyCheck({ kind: "moved", location }, cookie);
}

function replyCheck(reply: ApprovalCheckReply, cookie?: string): Response {
  return buildJsonReply(reply, 200, { ...NO_STORE, ...(cookie !== undefined && { "Set-Cookie": cookie }) });
}

export function serveAddAgentPhone(request: SignedInRequest, fields: URLSearchParams): Promise<Response> {
  return withPhones(request, async (approvalRequest) => {
    const started = await startAddition(approvalRequest, fields.get("agent") ?? "");
    return started === null ? buildMessagePage(409, "Can't add a phone", "Open the agent again and try once more.", { href: PagePath.Agents, label: "All agents" }) : redirectTo(toStepPath(started.nonce), started.cookie);
  });
}
