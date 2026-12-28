import type { Env } from "../env.ts";
import { GatewayPurpose } from "../gateway/gateway-frame.ts";
import { ACTIVITY_PATH, HEALTH_PATH } from "../gateway/gateway-path.ts";
import { GATEWAY_TIMEOUT, isRetryReply, OVER_LIMIT_STATUS } from "../gateway/retry-reply.ts";
import { discardPhoneReply, forwardToOwnedPhone } from "../gateway/gateway-forward.ts";
import { PHONE_READ_MAX_BYTES, readPhoneReplyText } from "../gateway/phone-reply-text.ts";
import type { SignedInRequest } from "../owner/owner-request.ts";
import { buildJsonReply, JSON_TYPE, NO_STORE } from "../shared/json-reply.ts";
import { ApiError, type PhoneActivityReply, type PhoneConnectionsReply, type PhoneHistoryReply, PhoneReadFailure } from "./owner-api.ts";
import { buildFailureReply } from "./api-replies.ts";
import { parseActivityPage, parsePhoneConnections } from "./phone-answers.ts";
import { findReadableSummary } from "./readable-summary.ts";
import { parsePhoneQuery, parseActivityQuery } from "./request-input.ts";

const REPLY_TIMEOUT_MS = 20_000;
const NOT_FOUND = 404;
const KEPT_ON_PHONE = 403;

type PhoneAnswer = { kind: "answer"; text: string } | { kind: "failed"; reason: PhoneReadFailure };

export async function servePhoneConnections(request: SignedInRequest): Promise<Response> {
  const phoneId = parsePhoneQuery(request.url.searchParams);
  if (phoneId === null) return buildFailureReply(ApiError.UnreadableRequest);
  const answer = await askPhone(request, phoneId, HEALTH_PATH);
  if (answer === null) return buildFailureReply(ApiError.UnknownPhone);
  if (answer.kind === "failed") return buildReadReply<PhoneConnectionsReply>(answer);
  const connections = parsePhoneConnections(answer.text);
  if (connections === null) return buildReadReply<PhoneConnectionsReply>({ kind: "failed", reason: PhoneReadFailure.NeedsUpdate });
  const agents = await listAgentsByRef(request.env, request.session.accountId, phoneId);
  return buildReadReply<PhoneConnectionsReply>({
    kind: "read", atMs: Date.now(), connections: connections.map((connection) => ({ ...connection, agentId: agents.get(connection.ref) ?? null })),
  });
}

export async function servePhoneActivity(request: SignedInRequest): Promise<Response> {
  const query = parseActivityQuery(request.url.searchParams);
  if (query === null) return buildFailureReply(ApiError.UnreadableRequest);
  const answer = await askPhone(request, query.phoneId, `${ACTIVITY_PATH}?${query.search}`);
  if (answer === null) return buildFailureReply(ApiError.UnknownPhone);
  if (answer.kind === "failed") return buildReadReply<PhoneActivityReply>(answer);
  const page = parseActivityPage(answer.text);
  return buildReadReply<PhoneActivityReply>(page === null ? { kind: "failed", reason: PhoneReadFailure.Unreadable } : { kind: "read", atMs: Date.now(), ...page });
}

export async function servePhoneHistory({ env, url, session }: SignedInRequest): Promise<Response> {
  const phoneId = parsePhoneQuery(url.searchParams);
  if (phoneId === null) return buildFailureReply(ApiError.UnreadableRequest);
  const phone = env.PHONE.get(env.PHONE.idFromName(phoneId));
  if (await phone.findPhoneStatus(session.accountId) === null) return buildFailureReply(ApiError.UnknownPhone);
  return buildJsonReply({ records: await phone.listConnectionRecords(session.accountId) } satisfies PhoneHistoryReply, 200, NO_STORE);
}

function buildReadReply<T>(reply: T): Response {
  return buildJsonReply(reply, 200, NO_STORE);
}

async function askPhone({ env, origin, session: { accountId } }: SignedInRequest, phoneId: string, path: string): Promise<PhoneAnswer | null> {
  const status = await env.PHONE.get(env.PHONE.idFromName(phoneId)).findPhoneStatus(accountId);
  if (status === null) return null;
  if (!status.isConnected) return { kind: "failed", reason: PhoneReadFailure.Offline };
  const reply = await forwardToOwnedPhone(env, phoneId, accountId, "GET", new URL(path, origin), { accept: JSON_TYPE }, "", GatewayPurpose.OwnerRead, undefined, REPLY_TIMEOUT_MS);
  if (reply.kind === "not-linked") return null;
  if (reply.res.status === 200) {
    const text = await readPhoneReplyText(reply.res, PHONE_READ_MAX_BYTES);
    return text === null ? { kind: "failed", reason: PhoneReadFailure.Unreadable } : { kind: "answer", text };
  }
  await discardPhoneReply(reply.res);
  return { kind: "failed", reason: toReadFailure(reply.res) };
}

function toReadFailure(res: Response): PhoneReadFailure {
  if (isRetryReply(res)) {
    if (res.status === OVER_LIMIT_STATUS) return PhoneReadFailure.TooManyReads;
    return res.status === GATEWAY_TIMEOUT[0] ? PhoneReadFailure.NoAnswer : PhoneReadFailure.Offline;
  }
  if (res.status === KEPT_ON_PHONE) return PhoneReadFailure.Private;
  return res.status === NOT_FOUND ? PhoneReadFailure.NeedsUpdate : PhoneReadFailure.Unreadable;
}

async function listAgentsByRef(env: Env, accountId: string, phoneId: string): Promise<Map<string, string>> {
  const ids = await env.OWNER.get(env.OWNER.idFromName(accountId)).listAgentSets();
  const pairs = await Promise.all(ids.map(async (id) => {
    const summary = await findReadableSummary(env, id, accountId);
    return (summary?.members ?? []).flatMap((member) => (member.phoneId === phoneId && member.connectionRef !== null ? [[member.connectionRef, id] as const] : []));
  }));
  return new Map(pairs.flat());
}
