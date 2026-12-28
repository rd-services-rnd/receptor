import { LINK_PATH, MCP_PATH } from "../gateway/gateway-path.ts";
import { type LinkPhoneReply, LinkRefusal } from "../api/owner-api.ts";
import type { Env } from "../env.ts";
import { saveAccountEmail } from "./account-email.ts";
import { parsePhoneLinkChoice, type PhoneLinkChoice } from "./account-phones.ts";
import { LINK_CODES_NAME, LINK_TRY_WINDOW_MS, parseLinkCode } from "./link-code.ts";
import { listPhoneLabels } from "./owner-devices.ts";
import { buildMessagePage } from "./owner-pages.ts";
import { isAccountFull, linkAccountPhone } from "./owner-phone.ts";
import type { SignedInRequest } from "./owner-request.ts";
import { buildAccountFullPage, buildLinkFormPage, LINK_CHOICE_FIELD, LINK_CHOICE_MISSING_TEXT, LINK_PHONE_LABEL } from "./phone-choice-pages.ts";

export async function serveLinkPage({ env, session: { accountId } }: SignedInRequest): Promise<Response> {
  const phones = await env.OWNER.get(env.OWNER.idFromName(accountId)).listPhones();
  return buildLinkFormPage(await listPhoneLabels(env, accountId, phones));
}

export async function serveLink(request: SignedInRequest, form: URLSearchParams): Promise<Response> {
  const { env, origin, session: { accountId } } = request;
  const asked = form.get(LINK_CHOICE_FIELD);
  const hasPhones = (await env.OWNER.get(env.OWNER.idFromName(accountId)).listPhones()).length > 0;
  const linkChoice = asked === null && hasPhones ? null : parsePhoneLinkChoice(asked);
  if (linkChoice === null) return buildMessagePage(400, "Choose how to link this phone", LINK_CHOICE_MISSING_TEXT, { href: LINK_PATH, label: LINK_PHONE_LABEL });
  const linked = await linkPhoneWithCode(request, form.get("code"), linkChoice);
  if (linked.kind === "linked") return buildMessagePage(200, "Phone linked", `Agents can connect to it at ${origin}${MCP_PATH}.`);
  return REFUSAL_PAGES[linked.reason]();
}

export async function linkPhoneWithCode({ env, auth, session }: SignedInRequest, typed: string | null, choice: PhoneLinkChoice): Promise<LinkPhoneReply> {
  const { accountId } = session;
  const owner = env.OWNER.get(env.OWNER.idFromName(accountId));
  if (!await owner.reserveLinkTry(Date.now())) return { kind: "refused", reason: LinkRefusal.TooManyTries };
  if (isAccountFull(await owner.listPhones(), choice)) await removePhonesThatLeft(env, accountId);
  if (isAccountFull(await owner.listPhones(), choice)) return { kind: "refused", reason: LinkRefusal.AccountFull };
  const code = parseLinkCode(typed);
  const phoneId = code === null ? null : await env.LINK_CODES.get(env.LINK_CODES.idFromName(LINK_CODES_NAME)).takeCode(code);
  if (!phoneId) return { kind: "refused", reason: LinkRefusal.CodeUnusable };
  await saveAccountEmail(env, auth, session);
  const linked = await linkAccountPhone(env, accountId, phoneId, choice);
  if (linked.kind === "linked") return { kind: "linked", phoneId };
  return { kind: "refused", reason: linked.kind === "full" ? LinkRefusal.AccountFull : LinkRefusal.AddressGone };
}

async function removePhonesThatLeft(env: Env, accountId: string): Promise<void> {
  const owner = env.OWNER.get(env.OWNER.idFromName(accountId));
  for (const phoneId of await owner.listPhones()) {
    const hasLeft = await env.PHONE.get(env.PHONE.idFromName(phoneId)).findPhoneStatus(accountId) === null;
    if (hasLeft) await owner.removePhone(phoneId);
  }
}

const REFUSAL_PAGES: Record<LinkRefusal, () => Response> = {
  [LinkRefusal.TooManyTries]: buildHeldOffReply,
  [LinkRefusal.AccountFull]: () => buildAccountFullPage(409),
  [LinkRefusal.CodeUnusable]: () => buildMessagePage(400, "Can't use this code", "This code may be wrong, expired or already used. Get a new one in Receptor on your phone."),
  [LinkRefusal.AddressGone]: () => buildMessagePage(400, "This phone's Receptor address is gone", "Set up the Receptor address again on the phone."),
};

function buildHeldOffReply(): Response {
  const res = buildMessagePage(429, "Too many link attempts", "Wait an hour, then get a new code on your phone.");
  res.headers.set("Retry-After", String(LINK_TRY_WINDOW_MS / 1000));
  return res;
}
