import { buildRouteTag } from "../../src/gateway/gateway-route.ts";
import { buildWorld, type Frame, phoneId, RedirectingPhone, routeKey } from "./gateway-world.ts";
import { readProtocolRelay } from "./protocol-relay-file.ts";

export const TOKEN = "aB3_-xYz0123456789abcdefAB";
const { requestBodyMaxBytes, bytesPerMegabyte, uploadLimitText } = readProtocolRelay().gateway;
export const UPLOAD_CAP = requestBodyMaxBytes;
export const UPLOAD_LIMIT_SENTENCE = uploadLimitText.replace("{mb}", String(Math.floor(UPLOAD_CAP / bytesPerMegabyte)));

export class FilePhone extends RedirectingPhone {
  constructor(private readonly answer: (frame: Frame) => unknown[] = (frame) => [okHead(frame, "text/plain"), { t: "chunk", id: frame.id, data: "ok" }]) { super(""); }
  get uploads(): Frame[] { return this.frames.filter(({ method }) => method !== "GET"); }
  protected override replyTo(frame: Frame): unknown[] { return this.answer(frame); }
}

export function okHead(frame: Frame, contentType: string, extra: Record<string, string> = {}) {
  return { t: "head", id: frame.id, status: 200, headers: { "content-type": contentType, ...extra } };
}

export async function routed(token = TOKEN, id = phoneId): Promise<string> {
  return `${id}.${await buildRouteTag(id, routeKey)}.${token}`;
}

export async function setUp(phone: RedirectingPhone = new FilePhone()) {
  const world = await buildWorld(undefined, null, phone);
  world.phoneRows.rows.set("owner", "user_owner1");
  return { ...world, phone };
}
