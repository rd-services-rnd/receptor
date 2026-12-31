import { LINK_PATH, OTHER_ACCOUNT_PATH } from "../gateway/gateway-path.ts";
import { buildAuthPage, escapeHtml } from "./owner-pages.ts";
import { ACCOUNT_PHONES_MAX } from "./account-phones.ts";

const REPLACE_PHONE_WARNING = "Replacing a phone unlinks the old phone. Its agents must connect again.";
const REPLACE_FOR_ALL_NOTE = "All connected apps stop using the phone you replace. You can then add this phone to each app in Receptor.";
export const NO_PHONES_LINKED = "No phones linked";
export const LINK_PHONE_LABEL = "Link a phone";
export const LINK_CHOICE_FIELD = "link";
const BACK_TO_LINKING_LABEL = "Back to linking";

export interface EnrolAccount {
  label: string | null;
  canChange: boolean;
}

export interface PhoneLabel {
  id: string;
  name: string;
  state: string;
}

const ADD_PHONE_TEXT = "Add a new phone";
export const LINK_CHOICE_MISSING_TEXT = `Pick ${ADD_PHONE_TEXT} or one of the Replace choices, then enter the code again.`;

function buildChoiceFields(phones: PhoneLabel[]): string {
  if (phones.length === 0) return `<input type="hidden" name="${LINK_CHOICE_FIELD}" value="new">`;
  return `<fieldset class="choices-group"><legend class="field-label">How to link this phone</legend><div class="choice-list">
<label class="choice"><input type="radio" name="${LINK_CHOICE_FIELD}" value="new" required><span class="choice-body"><span class="choice-title">${ADD_PHONE_TEXT}</span></span></label>
${phones.map((phone) => buildReplaceChoice(phone)).join("\n")}
</div><p class="field-note">${REPLACE_PHONE_WARNING}</p></fieldset>`;
}

function buildReplaceChoice({ id, name, state }: PhoneLabel, mark = ""): string {
  return `<label class="choice"><input type="radio" name="${LINK_CHOICE_FIELD}" value="${escapeHtml(id)}"${mark}><span class="choice-body"><span class="choice-title">Replace ${escapeHtml(name)}</span><span class="choice-sub">${escapeHtml(state)}</span></span></label>`;
}

function buildAccountLead({ label }: EnrolAccount): string {
  return label === null ? "" : `<p class="lead">It will be linked to ${escapeHtml(label)}.</p>`;
}

function buildOtherAccountForm({ canChange }: EnrolAccount, next: string): string {
  if (!canChange) return "";
  return `
<form method="post" action="${OTHER_ACCOUNT_PATH}"><input type="hidden" name="next" value="${escapeHtml(next)}"><div class="actions"><button class="btn" type="submit">Use a different account</button></div></form>`;
}

export function buildEnrolPageForAskingApp(action: string, account: EnrolAccount, phones: PhoneLabel[]): Response {
  return phones.length < ACCOUNT_PHONES_MAX ? buildEnrolFormPage(action, account, []) : buildReplaceOnlyPage(action, account, phones);
}

function buildReplaceOnlyPage(action: string, account: EnrolAccount, phones: PhoneLabel[]): Response {
  return buildAuthPage(200, "Replace a phone", `<h1>Replace a phone</h1>${buildAccountLead(account)}
<p class="lead">Your account already has ${ACCOUNT_PHONES_MAX} phones. Choose one to replace.</p>
<form method="post" action="${escapeHtml(action)}"><fieldset class="choices-group"><legend class="field-label">Phone to replace</legend><div class="choice-list">
${phones.map((phone) => buildReplaceChoice(phone, " required")).join("\n")}
</div><p class="field-note">${REPLACE_FOR_ALL_NOTE}</p></fieldset><div class="actions"><button class="btn primary" type="submit">Replace for all connected apps</button></div></form>${buildOtherAccountForm(account, action)}`);
}

export function buildEnrolFormPage(action: string, account: EnrolAccount, phones: PhoneLabel[]): Response {
  return buildAuthPage(200, "Link this phone", `<h1>Link this phone</h1>${buildAccountLead(account)}
<form method="post" action="${escapeHtml(action)}">${buildChoiceFields(phones)}<div class="actions"><button class="btn primary" type="submit">Link</button></div></form>${buildOtherAccountForm(account, action)}`);
}

export function buildLinkFormPage(phones: PhoneLabel[]): Response {
  return buildAuthPage(200, "Link your phone", `<h1>Link your phone</h1>
<p class="lead">Get a link code in Receptor on your phone.</p>
<form method="post" action="${LINK_PATH}"><div class="field"><label class="field-label" for="link-code">Link code</label><input id="link-code" class="code-input" name="code" placeholder="XXXX-XXXX-XXXX" autocomplete="one-time-code" autocapitalize="characters" spellcheck="false" required></div>${buildChoiceFields(phones)}<div class="actions"><button class="btn primary" type="submit">Link</button></div></form>`);
}

export function buildAccountFullPage(status: number, backHref: string = LINK_PATH): Response {
  return buildAuthPage(status, "Too many phones", `<h1>Too many phones</h1>
<p class="lead">You can link up to ${ACCOUNT_PHONES_MAX} phones. Go back to replace one. Or open Receptor on a linked phone and choose Remove this phone or Remove this iPhone.</p>
<div class="actions"><a class="btn primary" href="${escapeHtml(backHref)}">${BACK_TO_LINKING_LABEL}</a></div>`);
}
