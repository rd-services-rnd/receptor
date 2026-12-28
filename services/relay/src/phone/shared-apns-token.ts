import { DurableObject } from "cloudflare:workers";
import type { Env } from "../env.ts";
import { isJsonObject } from "../shared/logic.ts";
import { StorageKey } from "../storage/storage-key.ts";
import { type ApnsConfig, parseApnsConfig } from "./apns.ts";
import { type ApnsToken, importApnsSigningKey, isFreshApnsToken, signApnsJwt } from "./apns-token.ts";

const SHARED_TOKEN_NAME = "shared";

interface StoredApnsToken extends ApnsToken {
  teamId: string;
  keyId: string;
}

export class ApnsTokenDO extends DurableObject<Env> {
  private signing: Promise<ApnsToken | null> | null = null;

  constructor(ctx: DurableObjectState, env: Env, private readonly nowMs: () => number = Date.now) {
    super(ctx, env);
  }

  async getOrSignToken(): Promise<ApnsToken | null> {
    const config = parseApnsConfig(this.env);
    if (config.kind !== "configured") return null;
    const stored = parseStoredApnsToken(this.ctx.storage.kv.get(StorageKey.ApnsToken));
    if (stored !== null && isTokenFor(stored, config.config) && isFreshApnsToken(stored, this.nowMs())) {
      return { token: stored.token, issuedAtMs: stored.issuedAtMs };
    }
    this.signing ??= this.signAndStore(config.config).finally(() => { this.signing = null; });
    return this.signing;
  }

  private async signAndStore({ privateKey, teamId, keyId }: ApnsConfig): Promise<ApnsToken | null> {
    const key = await importApnsSigningKey(privateKey);
    if (key === null) return null;
    const issuedAtMs = this.nowMs();
    const token = await signApnsJwt(key, teamId, keyId, issuedAtMs);
    this.ctx.storage.kv.put(StorageKey.ApnsToken, { token, issuedAtMs, teamId, keyId } satisfies StoredApnsToken);
    return { token, issuedAtMs };
  }
}

export function getSharedApnsToken(tokens: Env["APNS_TOKEN"]): Promise<ApnsToken | null> {
  return tokens.get(tokens.idFromName(SHARED_TOKEN_NAME)).getOrSignToken();
}

function isTokenFor(stored: StoredApnsToken, config: ApnsConfig): boolean {
  return stored.teamId === config.teamId && stored.keyId === config.keyId;
}

function parseStoredApnsToken(value: unknown): StoredApnsToken | null {
  if (!isJsonObject(value)) return null;
  const { token, issuedAtMs, teamId, keyId } = value;
  return typeof token === "string" && typeof issuedAtMs === "number" && typeof teamId === "string" && typeof keyId === "string"
    ? { token, issuedAtMs, teamId, keyId }
    : null;
}
