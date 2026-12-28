import { test } from "node:test";
import assert from "node:assert/strict";
import { ApiPath } from "../../src/api/owner-api.ts";
import { PHONE_READ_MAX_BYTES } from "../../src/gateway/phone-reply-text.ts";
import { REPLY_WINDOW_BYTES } from "../../src/gateway/gateway-frame.ts";
import { buildWorld, linkOwnerPhone, ownerCookie, phoneId as linkedPhoneId, RedirectingPhone, worker } from "../support/gateway-world.ts";
import { GATEWAY_ORIGIN } from "../support/owner-jwt.ts";
import { parseActivityQuery, parsePhoneQuery } from "../../src/api/request-input.ts";

const phoneId = "0123456789ab";
const OTHER = "ba9876543210";

test("a phone read names exactly one phone", () => {
  assert.equal(parsePhoneQuery(new URLSearchParams({ phone: OTHER })), OTHER);
  for (const bad of ["", "phone=XYZ", `phone=${OTHER}&x=1`, `phone=${OTHER}&phone=${phoneId}`, "x=1"]) assert.equal(parsePhoneQuery(new URLSearchParams(bad)), null, bad);
});

test("an Activity read asks for one page of at most 200 entries", () => {
  assert.deepEqual(parseActivityQuery(new URLSearchParams({ phone: OTHER })), { phoneId: OTHER, search: "limit=50" });
  assert.deepEqual(parseActivityQuery(new URLSearchParams({ limit: "200", phone: OTHER, before: "42" })), { phoneId: OTHER, search: "before=42&limit=200" });
  for (const bad of ["limit=50", `phone=${OTHER}&limit=201`, `phone=${OTHER}&limit=0`, `phone=${OTHER}&before=0`, `phone=${OTHER}&before=-1`, `phone=${OTHER}&limit=5&limit=6`, `phone=${OTHER}&toString=1`]) {
    assert.equal(parseActivityQuery(new URLSearchParams(bad)), null, bad);
  }
});

class PaddingPhone extends RedirectingPhone {
  private id = "";
  constructor(private paddingBytes: number) { super(""); }
  override send(sent: string) {
    const { t, id, bytes = REPLY_WINDOW_BYTES } = JSON.parse(sent) as { t: string; id: string; bytes?: number };
    if (t === "req") this.id = id;
    queueMicrotask(() => {
      if (t === "req") this.emit({ t: "head", id, status: 200, headers: { "content-type": "application/json" } });
      if (t === "req") this.emit({ t: "chunk", id, data: '{"entries":[],"more":false}' });
      this.pad(bytes);
    });
  }
  private pad(bytes: number) {
    const sent = Math.min(bytes, this.paddingBytes);
    this.paddingBytes -= sent;
    if (sent > 0) this.emit({ t: "chunk", id: this.id, data: " ".repeat(sent) });
    if (this.paddingBytes === 0) this.emit({ t: "end", id: this.id });
  }
  private emit(reply: object) {
    for (const listener of this.listeners.message ?? []) listener({ data: JSON.stringify(reply) });
  }
}

test("the dashboard stops reading a phone's answer that is too large and says it couldn't be read", async () => {
  for (const [paddingBytes, kind] of [[10, "read"], [PHONE_READ_MAX_BYTES, "failed"]] as const) {
    const { env, sockets } = await buildWorld(undefined, null, new PaddingPhone(paddingBytes));
    await linkOwnerPhone(env);
    sockets.push({ readyState: WebSocket.OPEN });
    const res = await worker.fetch(new Request(`${GATEWAY_ORIGIN}${ApiPath.PhoneActivity}?phone=${linkedPhoneId}`, { headers: { Cookie: await ownerCookie() } }), env as never);
    const reply = await res.json() as { kind: string; reason?: string };
    assert.equal(reply.kind, kind);
    assert.equal(reply.reason, kind === "failed" ? "unreadable" : undefined);
  }
});
