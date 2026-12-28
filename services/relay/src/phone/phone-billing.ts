import { REQUEST_ID_BYTES } from "../gateway/gateway-binary.ts";
import { GatewayPurpose } from "../gateway/gateway-frame.ts";
import type { UsageFlush } from "../gateway/gateway-sockets.ts";
import type { LimitDecision, OwnerDO } from "../owner/owner.ts";
import { randomHex } from "../shared/logic.ts";
import { buildLimitLine, buildLimitNoticeKey } from "../usage/limits.ts";
import { CallEnd } from "./connection-records.ts";

interface PhoneBillingEdges {
  findOwner: () => Promise<string | null>;
  getOwnerStub: (accountId: string) => DurableObjectStub<OwnerDO>;
  sendToPhone: (line: string) => boolean;
  cutOverLimit: (requestId: string) => UsageFlush[];
  nowMs: () => number;
  recordUnsentCall: (requestId: string, purpose: GatewayPurpose, end: CallEnd.OverLimit) => void;
}

const isBilled = ({ purpose }: UsageFlush): boolean => purpose !== GatewayPurpose.OwnerRead;

export class PhoneBilling {
  constructor(private readonly edges: PhoneBillingEdges) {}

  async bill(ended: UsageFlush[]): Promise<void> {
    const flushes = ended.filter(isBilled);
    if (flushes.length === 0) return;
    const owner = await this.findOwnerStub();
    if (!owner) return console.warn("Gateway usage had no owner to bill");
    for (const flush of flushes) {
      const decision = await owner.recordGatewayUsage(flush.usage, flush.atMs, this.edges.nowMs());
      if (decision.state.kind === "within") continue;
      await this.tellPhoneOfLimit(decision);
      await this.bill(this.edges.cutOverLimit(flush.id));
    }
  }

  async billReleasedOwner(accountId: string, ended: UsageFlush[]): Promise<void> {
    try {
      for (const flush of ended.filter(isBilled)) await this.edges.getOwnerStub(accountId).recordGatewayUsage(flush.usage, flush.atMs, this.edges.nowMs());
    } catch {
      console.warn("Last gateway usage of a released phone not billed");
    }
  }

  async recordOverLimit(requestId: string, purpose: GatewayPurpose, decision: LimitDecision | null): Promise<void> {
    this.edges.recordUnsentCall(requestId, purpose, CallEnd.OverLimit);
    if (decision !== null) await this.tellPhoneOfLimit(decision);
  }

  async recordOverLimitToolCall(): Promise<void> {
    const owner = await this.findOwnerStub();
    if (owner) await this.recordOverLimit(randomHex(REQUEST_ID_BYTES), GatewayPurpose.DeviceSet, await owner.decideCallLimit(this.edges.nowMs()));
  }

  private async tellPhoneOfLimit(decision: LimitDecision): Promise<void> {
    if (!decision.isNoticeDue || decision.state.kind !== "over") return;
    if (this.edges.sendToPhone(buildLimitLine(decision.state))) return;
    const owner = await this.findOwnerStub();
    await owner?.clearLimitNotice(buildLimitNoticeKey(decision.state));
  }

  async recordFileLinkRequest(): Promise<void> {
    const owner = await this.findOwnerStub();
    if (!owner) return console.warn("Gateway file link had no owner to count against");
    await owner.recordFileLinkRequest(this.edges.nowMs());
  }

  private async findOwnerStub(): Promise<DurableObjectStub<OwnerDO> | null> {
    const accountId = await this.edges.findOwner();
    return accountId === null ? null : this.edges.getOwnerStub(accountId);
  }
}
