import { readTestClockMs } from "./clock.ts";

export interface PhoneTokenReply { connection_ref: string; access_token: string; refresh_token: string; expires_in: number }

export enum TokensEnd {
  AtApproval = "at-approval",
  AtExchange = "at-exchange",
}

interface AccessToken { ref: string; endsAtMs: number }
interface RefreshToken { ref: string; reply: PhoneTokenReply | null }

export class PhoneTokenStore {
  private readonly access = new Map<string, AccessToken>();
  private readonly refresh = new Map<string, RefreshToken>();

  constructor(private readonly end: TokensEnd) {}

  endAtApproval(ref: string): void {
    if (this.end === TokensEnd.AtApproval) this.endAll(ref);
  }

  endAll(ref: string): void {
    for (const [token, held] of this.access) if (held.ref === ref) this.access.delete(token);
    for (const [token, held] of this.refresh) if (held.ref === ref) this.refresh.delete(token);
  }

  isRefused(authorization: string | undefined): boolean {
    const held = this.access.get(authorization?.replace(/^Bearer /, "") ?? "");
    return held === undefined || held.endsAtMs <= readTestClockMs();
  }

  findReply(form: URLSearchParams): PhoneTokenReply | "refused" | undefined {
    if (form.get("grant_type") !== "refresh_token") return undefined;
    const held = this.refresh.get(form.get("refresh_token") ?? "");
    return held === undefined ? "refused" : held.reply ?? undefined;
  }

  save(form: URLSearchParams, reply: PhoneTokenReply, replacedRef: string | undefined): void {
    if (replacedRef !== undefined) this.endAll(replacedRef);
    const used = this.refresh.get(form.get("refresh_token") ?? "");
    if (used !== undefined) used.reply = reply;
    this.access.set(reply.access_token, { ref: reply.connection_ref, endsAtMs: readTestClockMs() + reply.expires_in * 1000 });
    this.refresh.set(reply.refresh_token, { ref: reply.connection_ref, reply: null });
  }
}
