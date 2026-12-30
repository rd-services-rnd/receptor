const FORM_SCHEME = "https:";
const LINE_BREAK = /[\r\n]/;

export interface ReturnForm {
  action: string;
  fields: [string, string][];
}

export function toReturnForm(callback: string): ReturnForm | null {
  const { protocol, origin, pathname, searchParams } = new URL(callback);
  const fields = [...searchParams];
  if (protocol !== FORM_SCHEME || fields.flat().some((text) => LINE_BREAK.test(text))) return null;
  return { action: origin + pathname, fields };
}
