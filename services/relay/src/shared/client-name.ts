const NAME_MAX_CHARS = 100;
export const UNSEEN = /[\u0000-\u001F\u007F-\u009F\u061C\u200B-\u200F\u2028-\u202E\u2060-\u206F\uFEFF]/;

const DRAWS_NOTHING = /[\p{Cc}\p{Zl}\p{Zp}\p{Default_Ignorable_Code_Point}]/gu;

export function removeUnseen(text: string): string {
  return text.replace(DRAWS_NOTHING, "");
}

export function parseClientName(value: string): string | null {
  const name = value.trim().slice(0, NAME_MAX_CHARS);
  return name === "" || UNSEEN.test(name) ? null : name;
}
