import { LINK_PATH } from "../gateway/gateway-path.ts";
import { buildAuthPage, escapeHtml } from "./owner-pages.ts";
import { ACCOUNT_PHONES_MAX } from "./account-phones.ts";

const REPLACE_PHONE_WARNING = "Replacing a phone unlinks the old phone. Its agents must connect again.";
export const NO_PHONES_LINKED = "No phones linked";
export const LINK_PHONE_LABEL = "Link a phone";
export const LINK_CHOICE_FIELD = "link";
const BACK_TO_LINKING_LABEL = "Back to linking";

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
${phones.map((phone) => `<label class="choice"><input type="radio" name="${LINK_CHOICE_FIELD}" value="${escapeHtml(phone.id)}"><span class="choice-body"><span class="choice-title">Replace ${escapeHtml(phone.name)}</span><span class="choice-sub">${escapeHtml(phone.state)}</span></span></label>`).join("\n")}
</div><p class="field-note">${REPLACE_PHONE_WARNING}</p></fieldset>`;
}

export function buildEnrolFormPage(action: string, accountLabel: string | null, phones: PhoneLabel[]): Response {
  const account = accountLabel === null ? "" : `<p class="lead">It will be linked to ${escapeHtml(accountLabel)}.</p>`;
  return buildAuthPage(200, "Add this phone", `<h1>Add this phone</h1>${account}
<form method="post" action="${escapeHtml(action)}">${buildChoiceFields(phones)}<div class="actions"><button class="btn primary" type="submit">Add this phone</button></div></form>`);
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
