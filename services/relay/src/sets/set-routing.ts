import { sha256Hex } from "../shared/logic.ts";
import { issueTransfer, TRANSFER_HEADER } from "./set-transfer.ts";
import { openAddition } from "./set-addition.ts";
import type { Env } from "../env.ts";
import { buildForwardedHeaders, discardPhoneReply, forwardToOwnedPhone, saveRelayRefusal } from "../gateway/gateway.ts";
import { GatewayPurpose } from "../gateway/gateway-frame.ts";
import type { Checkout, SelectedMember } from "./agent-set.ts";
import { deviceList, isDeviceList, listDevices, lostAnswer, unavailableDevice } from "./set-devices.ts";
import { findTokenRef, TokensEnd } from "./set-members.ts";
import { setObject } from "./set-object.ts";
import type { SetGrant } from "./set-oauth.ts";
import { READ_ON, redeemPhone, sealForSignIns, SET_SUPPORT, SET_VERSION, type PhoneContext } from "./set-phone.ts";
import { parseMessage, protocol, toolError, type Call, type ToolSurface } from "./set-protocol.ts";
import { serveNamedCall } from "./named-call.ts";
import { MCP_PATH } from "../gateway/gateway-path.ts";
import { openPhone, type PhoneTokens } from "./set-seal.ts";
import { admitToolCall, answerHandshake, toOverLimitToolError } from "./set-limits.ts";
import { RelayRefusalKind } from "../phone/phone-status.ts";

interface PhoneAccess {
  token: string;
  tokenRef: string;
}

type AccessAnswer = PhoneAccess | "busy" | "ended" | "replaced" | null;

async function access(env: Env, context: PhoneContext, generation: string): Promise<AccessAnswer> {
  const { id, key, phoneId } = context;
  const set = setObject(env, id);
  const checkout = await set.checkoutForGrant(phoneId, context.account, generation);
  if (!checkout) return "ended";
  if (!("sealed" in checkout)) return checkout.kind === "busy" ? "busy" : null;
  const tokens = await unseal(context, checkout);
  if (checkout.kind === "access") return tokens && { token: tokens.access, tokenRef: checkout.tokenRef };
  const { deadlineMs, lock } = checkout;
  async function renew() {
    if (!tokens || Date.now() >= deadlineMs) return "not_sent" as const;
    const issued = await redeemPhone(env, context, tokens.clientId, { grant_type: "refresh_token", refresh_token: tokens.refresh }, deadlineMs);
    return typeof issued === "string" ? issued : { issued, issue: await sealForSignIns(context, issued, await set.listRecipients(phoneId, null), key) };
  }
  let timer: ReturnType<typeof setTimeout> | null = null;
  const timeout = new Promise<"not_sent">(resolve => {
    timer = setTimeout(() => resolve("not_sent"), Math.max(0, deadlineMs - Date.now()));
  });
  const renewed = await Promise.race([renew(), timeout]).catch(() => {
    console.warn("Phone refresh interrupted");
    return "not_sent" as const;
  }).finally(() => clearTimeout(timer));
  const end = await set.finishRefresh(phoneId, lock, typeof renewed === "string" ? renewed : renewed.issue);
  if (end === TokensEnd.Replaced) return "replaced";
  if (end === TokensEnd.Awaiting) return "busy";
  if (typeof renewed === "string" || renewed.issued.expiresAtMs <= Date.now()) return null;
  const tokenRef = findTokenRef(renewed.issue.seals);
  return tokenRef === null ? null : { token: renewed.issued.tokens.access, tokenRef };
}

async function unseal({ id, key, phoneId }: PhoneContext, { sealed, sender, locked }: Extract<Checkout, { sealed: string }>): Promise<PhoneTokens | null> {
  const opening = sender === undefined ? key : await openAddition(key, id, locked, sender);
  return opening === null ? null : openPhone(opening, id, phoneId, sealed);
}

interface PhoneCall {
  context: PhoneContext;
  generation: string;
  selected: SelectedMember & { signedOut: boolean };
  headers: Headers;
  url: URL;
  body: string;
  call: Call;
  signal: AbortSignal;
}

function isToolAnswer(status: number): boolean {
  const isRedirect = status >= 300 && status < 400;
  return !isRedirect && status !== 401 && status < 500;
}

function withoutSignInHeaders(res: Response): Response {
  res.headers.delete("WWW-Authenticate");
  res.headers.delete("Location");
  return res;
}

async function dispatch(env: Env, phoneCall: PhoneCall, isRetry = false): Promise<Response | null> {
  const { context, generation, selected, headers, url, body, call, signal } = phoneCall;
  const { account, phoneId, id } = context;
  const set = setObject(env, id);
  const phone = env.PHONE.get(env.PHONE.idFromName(phoneId));
  const unavailable = async () => {
    const roster = await set.findRosterForSignIn(generation);
    const member = roster?.members.find(m => m.phoneId === phoneId);
    if (!roster?.members.some(m => !m.signedOut)) return null;
    return unavailableDevice(call, await listDevices(env, roster), member?.device, member?.signedOut);
  };
  const busy = () => toolError(call, "This device is refreshing its connection. Try again.");
  const retry = () => isRetry ? busy() : dispatch(env, phoneCall, true);
  if (selected.signedOut) return unavailable();
  if (!await phone.supportsDeviceSets(account, { allowWake: true })) {
    await phone.recordOfflineCall(account);
    return unavailable();
  }
  const pending = access(env, context, generation);
  env.waitForPhoneAccess?.(pending);
  const grant = await pending;
  if (signal.aborted) return new Response(null, { status: 204 });
  if (grant === "ended") return null;
  if (grant === "busy") return busy();
  if (grant === "replaced") return retry();
  if (!grant) return unavailable();
  const running = await set.begin(generation, selected, grant.tokenRef);
  if (running === TokensEnd.Replaced) return retry();
  if (!running) return unavailable();
  const forwarded = buildForwardedHeaders(headers, "Bearer " + grant.token);
  forwarded[SET_SUPPORT] = SET_VERSION;
  const permission = await issueTransfer(env, context, running.membership);
  if (permission) forwarded[TRANSFER_HEADER] = permission;
  if (running.source) forwarded[READ_ON] = running.source;
  const report = (read: boolean | null) => set.end(running.id, read);
  const reply = await forwardToOwnedPhone(env, phoneId, account, "POST", url, forwarded, body, GatewayPurpose.DeviceSet, report, undefined, undefined, signal);
  await saveRelayRefusal(env, phoneId, reply);
  if (reply.kind === "reply" && reply.refusal === RelayRefusalKind.OverLimit) {
    await report(null);
    return toOverLimitToolError(call, reply.res);
  }
  if (reply.kind === "reply" && isToolAnswer(reply.res.status)) {
    if (reply.res.status === 429 || reply.res.status === 413) await report(null);
    return withoutSignInHeaders(reply.res);
  }
  await report(null);
  const isRefused = reply.kind === "not-linked" || reply.res.status === 401;
  const end = isRefused ? await set.signOut(phoneId, grant.tokenRef) : null;
  if (reply.kind === "reply") await discardPhoneReply(reply.res);
  if (end === TokensEnd.Replaced) return retry();
  if (end === TokensEnd.Awaiting) return busy();
  return !isRefused && reply.mayHaveRun ? lostAnswer(call, selected.device) : unavailable();
}

export async function serveSetMcp(env: Env, grant: SetGrant, accessHash: string, headers: Headers, url: URL, body: string, signal: AbortSignal, surface: ToolSurface) {
  const set = setObject(env, grant.id);
  const generation = await sha256Hex(grant.key);
  const roster = await set.authoriseRosterAndRetireRetry(generation, accessHash);
  if (!roster?.members.length) return null;
  const { account, members } = roster;
  if (await env.OWNER.get(env.OWNER.idFromName(account)).isBlocked()) return null;
  const message = parseMessage(body);
  if (message instanceof Response) return answerHandshake(env, account, message);
  const target = protocol(message, headers, members.map(m => m.device), surface);
  if (target instanceof Response) return answerHandshake(env, account, target);
  const isAnsweredHere = target.kind === "answered" || (target.kind === "command" && isDeviceList(target.name, target.args.cmd));
  const member = isAnsweredHere || target.device === null ? null : members.find(m => m.device === target.device)!;
  const { call } = target;
  const admission = await admitToolCall(env, { account, agentId: grant.id, generation, phoneId: member?.phoneId ?? null }, call);
  if (admission.kind === "refused") return admission.reply;
  if (target.kind === "answered") return target.answer;
  const list = () => listDevices(env, roster);
  const phoneUrl = new URL(MCP_PATH + url.search, url);
  const sendTo = (selected: PhoneCall["selected"], headers: Headers, body: string) => {
    const context = { ...grant, account, phoneId: selected.phoneId, origin: url.origin };
    return dispatch(env, { context, generation, selected, headers, url: phoneUrl, body, call, signal });
  };
  if (target.kind === "named") return serveNamedCall(target, headers, list, (headers, body) => sendTo(member!, headers, body));
  if (member === null) return deviceList(call, target.args.cmd, await list());
  return sendTo(member, headers, target.body);
}
