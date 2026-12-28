import { DurableObject } from "cloudflare:workers";
import type { Env } from "../env.ts";
import { buildLinkCode, LINK_CODE_BYTES, LINK_CODE_TTL_MS, parseLinkCode } from "./link-code.ts";
import { ID_RE, sha256Hex } from "../shared/logic.ts";

const CODE_PREFIX = "code:";
const PHONE_CODE_PREFIX = "phone-code:";
const DELETE_KEYS_MAX = 128;

interface StoredCode {
  phone: string;
  expiresAtMs: number;
}

export interface IssuedLinkCode {
  code: string;
  expiresAtMs: number;
}

export class LinkCodesDO extends DurableObject<Env> {
  constructor(ctx: DurableObjectState, env: Env, private readonly nowMs: () => number = Date.now) {
    super(ctx, env);
  }

  async createCode(phoneId: string): Promise<IssuedLinkCode> {
    const now = this.nowMs();
    const previous = await this.ctx.storage.get<unknown>(PHONE_CODE_PREFIX + phoneId);
    if (typeof previous === "string") await this.ctx.storage.delete([CODE_PREFIX + previous]);
    const code = buildLinkCode(crypto.getRandomValues(new Uint8Array(LINK_CODE_BYTES)));
    const hash = await sha256Hex(parseLinkCode(code)!);
    const expiresAtMs = now + LINK_CODE_TTL_MS;
    await this.ctx.storage.put({
      [CODE_PREFIX + hash]: { phone: phoneId, expiresAtMs } satisfies StoredCode,
      [PHONE_CODE_PREFIX + phoneId]: hash,
    });
    if (await this.ctx.storage.getAlarm() === null) await this.ctx.storage.setAlarm(expiresAtMs);
    return { code, expiresAtMs };
  }

  async alarm(): Promise<void> {
    const now = this.nowMs();
    await this.deleteExpired(now);
    const isAnyLeft = (await this.ctx.storage.list({ prefix: CODE_PREFIX, limit: 1 })).size > 0;
    if (isAnyLeft) await this.ctx.storage.setAlarm(now + LINK_CODE_TTL_MS);
  }

  async takeCode(code: string): Promise<string | null> {
    const hash = await sha256Hex(code);
    const stored = parseStoredCode(await this.ctx.storage.get<unknown>(CODE_PREFIX + hash));
    if (!stored) return null;
    await this.ctx.storage.delete([CODE_PREFIX + hash, PHONE_CODE_PREFIX + stored.phone]);
    return stored.expiresAtMs > this.nowMs() ? stored.phone : null;
  }

  private async deleteExpired(now: number): Promise<void> {
    const expired: string[] = [];
    for (const [key, value] of await this.ctx.storage.list<unknown>({ prefix: CODE_PREFIX })) {
      const stored = parseStoredCode(value);
      if (stored && stored.expiresAtMs > now) continue;
      expired.push(key);
      if (stored) expired.push(PHONE_CODE_PREFIX + stored.phone);
    }
    for (let start = 0; start < expired.length; start += DELETE_KEYS_MAX) await this.ctx.storage.delete(expired.slice(start, start + DELETE_KEYS_MAX));
  }
}

function parseStoredCode(value: unknown): StoredCode | null {
  if (typeof value !== "object" || value === null) return null;
  const { phone, expiresAtMs } = value as Record<string, unknown>;
  return typeof phone === "string" && ID_RE.test(phone) && typeof expiresAtMs === "number" ? { phone, expiresAtMs } : null;
}
