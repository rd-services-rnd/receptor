const UNSEEN = /[\u0000-\u0008\u000B-\u001F\u007F-\u009F\u061C\u200B\u200E\u200F\u202A-\u202E\u2060-\u206F\uFEFF]/g;
const HEX = 16;
const HEX_DIGITS = 4;

export function toVisible(text: string): string {
  return text.replace(UNSEEN, (char) => `[U+${char.charCodeAt(0).toString(HEX).toUpperCase().padStart(HEX_DIGITS, "0")}]`);
}
