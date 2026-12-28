export const LINK_CODES_NAME = "link-codes";
export const LINK_CODE_TTL_MS = 10 * 60_000;
export const LINK_CODE_BYTES = 12;
export const LINK_TRIES_MAX = 5;
export const LINK_TRY_WINDOW_MS = 60 * 60_000;

const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
const LOOK_ALIKES: Record<string, string> = { O: "0", I: "1", L: "1" };
const GROUP = 4;

export function buildLinkCode(random: Uint8Array): string {
  const chars = Array.from(random.slice(0, LINK_CODE_BYTES), (b) => ALPHABET[b & 31]).join("");
  return chars.match(new RegExp(`.{${GROUP}}`, "g"))!.join("-");
}

export function parseLinkCode(input: unknown): string | null {
  if (typeof input !== "string") return null;
  const chars = input.toUpperCase().replace(/[\s-]/g, "").replace(/[OIL]/g, (c) => LOOK_ALIKES[c]);
  return chars.length === LINK_CODE_BYTES && [...chars].every((c) => ALPHABET.includes(c)) ? chars : null;
}
