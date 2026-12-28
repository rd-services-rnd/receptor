import { RelayEnd } from "../phone/connection-records.ts";
import { readBytesUpTo } from "./forward-input.ts";

export const PHONE_ANSWER_MAX_BYTES = 64 * 1024;
export const PHONE_READ_MAX_BYTES = 4 * 1024 * 1024;

export async function readPhoneReplyText(res: Response, maxBytes: number): Promise<string | null> {
  const bytes = await readBytesUpTo(res.body, maxBytes, RelayEnd.Failed);
  if (bytes === null) console.warn("Phone reply too large");
  return bytes === null ? null : new TextDecoder().decode(bytes);
}
