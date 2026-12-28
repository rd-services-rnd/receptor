import { LinkRefusal } from "../../../src/api/owner-api.ts";
import { LINK_CODE_BYTES } from "../../../src/owner/link-code.ts";

const GROUP_CHARS = 4;
const NOT_CODE = /[^0-9A-Z]/g;

export function toTidyLinkCode(typed: string): string {
  const chars = typed.toUpperCase().replace(NOT_CODE, "").slice(0, LINK_CODE_BYTES);
  return (chars.match(new RegExp(`.{1,${GROUP_CHARS}}`, "g")) ?? []).join("-");
}

export function isWholeLinkCode(code: string): boolean {
  return code.replace(NOT_CODE, "").length === LINK_CODE_BYTES;
}

export const LINK_CODE_SHAPE = "XXXX-XXXX-XXXX";
export const SHORT_CODE_TEXT = `A link code has ${LINK_CODE_BYTES} letters and numbers.`;

export function toLinkRefusalText(reason: LinkRefusal, phonesMax: number): string {
  switch (reason) {
    case LinkRefusal.CodeUnusable: return "This code is wrong, has expired or was already used. Get a new one in Receptor on the phone.";
    case LinkRefusal.AccountFull: return `You can link up to ${phonesMax} phones. Replace one instead.`;
    case LinkRefusal.TooManyTries: return "Too many attempts. Wait an hour, then get a new code on the phone.";
    case LinkRefusal.AddressGone: return "This phone's Receptor address has stopped working. Set it up again on the phone, then get a new code.";
  }
}
