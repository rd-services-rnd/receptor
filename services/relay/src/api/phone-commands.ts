import type { Env } from "../env.ts";
import { linkPhoneWithCode } from "../owner/owner-link.ts";
import { type NarrowCommand, NarrowKind } from "../owner/narrow-command.ts";
import { disconnectConnection, disconnectPhone, narrowPhone } from "../owner/phone-narrowing.ts";
import type { SignedInRequest } from "../owner/owner-request.ts";
import { parseDeviceName } from "../phone/phone-status.ts";
import { buildJsonReply, NO_STORE } from "../shared/json-reply.ts";
import { buildFailureReply } from "./api-replies.ts";
import {
  ApiError, type ClearPhoneRequest, type CutOffReply, type DisconnectConnectionRequest, type DoneReply, type LinkPhoneReply, type LinkPhoneRequest,
  type PauseReply, type PauseRequest, type PhoneRequest, type UpdatePhoneReply, type UpdatePhoneRequest,
} from "./owner-api.ts";

type Serve<T> = (request: SignedInRequest, input: T) => Promise<Response>;

function onOwnPhone<T extends PhoneRequest>(serve: Serve<T>): Serve<T> {
  return async (request, input) => {
    const { env, session: { accountId } } = request;
    return await isAccountPhone(env, accountId, input.phoneId) ? serve(request, input) : buildFailureReply(ApiError.UnknownPhone);
  };
}

async function isAccountPhone(env: Env, accountId: string, phoneId: string): Promise<boolean> {
  return (await getOwner(env, accountId).listPhones()).includes(phoneId) || await getPhone(env, phoneId).findPhoneStatus(accountId) !== null;
}

const getOwner = (env: Env, accountId: string) => env.OWNER.get(env.OWNER.idFromName(accountId));
const getPhone = (env: Env, phoneId: string) => env.PHONE.get(env.PHONE.idFromName(phoneId));

export const servePause = onOwnPhone<PauseRequest>(async ({ env, origin, session }, { phoneId, ref }) => {
  const command: NarrowCommand = ref === null ? { kind: NarrowKind.Pause } : { kind: NarrowKind.PauseAgent, ref };
  const result = await narrowPhone(env, origin, session.accountId, phoneId, command);
  return buildJsonReply({ phone: { phoneId, result } } satisfies PauseReply, 200, NO_STORE);
});

export const serveDisconnectConnection = onOwnPhone<DisconnectConnectionRequest>(async ({ env, session: { accountId } }, { phoneId, ref }) => {
  const result = await disconnectConnection(env, accountId, phoneId, ref);
  return buildJsonReply({ isCutOff: true, phones: [{ phoneId, result }] } satisfies CutOffReply, 200, NO_STORE);
});

export const serveDisconnectPhone = onOwnPhone<PhoneRequest>(async ({ env, origin, session: { accountId } }, { phoneId }) => {
  const result = await disconnectPhone(env, origin, accountId, phoneId);
  return buildJsonReply({ isCutOff: true, phones: [{ phoneId, result }] } satisfies CutOffReply, 200, NO_STORE);
});

export const serveClearPhone = onOwnPhone<ClearPhoneRequest>(async ({ env, session: { accountId } }, { phoneId, what }) => {
  const phone = getPhone(env, phoneId);
  await (what === "history" ? phone.clearConnectionRecords(accountId) : phone.clearRelayRefusalCounts(accountId));
  return buildDoneReply();
});

export const serveUpdatePhone = onOwnPhone<UpdatePhoneRequest>(async ({ env, session: { accountId } }, { phoneId, name, isOfferedToAgents }) => {
  const parsed = parseDeviceName(name);
  const isSaved = parsed !== null && await getPhone(env, phoneId).savePickerChoice(accountId, parsed, !isOfferedToAgents);
  const reply: UpdatePhoneReply = isSaved ? { kind: "saved" } : { kind: "refused", reason: "unusable" };
  return buildJsonReply(reply, 200, NO_STORE);
});

export const serveUnlinkPhone = onOwnPhone<PhoneRequest>(async ({ env, session: { accountId } }, { phoneId }) => {
  await getPhone(env, phoneId).releaseOwner(accountId);
  await getOwner(env, accountId).removePhone(phoneId);
  return buildDoneReply();
});

export async function serveLinkPhone(request: SignedInRequest, { code, replacedPhoneId }: LinkPhoneRequest): Promise<Response> {
  const linked = await linkPhoneWithCode(request, code, replacedPhoneId === null ? { kind: "add" } : { kind: "replace", phoneId: replacedPhoneId });
  return buildJsonReply(linked satisfies LinkPhoneReply, 200, NO_STORE);
}

function buildDoneReply(): Response {
  return buildJsonReply({ isDone: true } satisfies DoneReply, 200, NO_STORE);
}
