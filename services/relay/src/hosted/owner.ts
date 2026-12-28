import type { ClerkState, ClerkStatus } from "../owner/clerk-status.ts";
import { OwnerKey, OwnerDO as RelayOwner } from "../owner/owner.ts";
import { Tier } from "../usage/tier.ts";
import { decideSubscriptions, isSubscriptionsChanged, NO_SUBSCRIPTIONS, parseStoredSubscriptions, type Subscriptions, type TierChange, TierChangeOutcome, toAccountTier } from "./tier-change.ts";

const SUBSCRIPTIONS = "subscriptions";

function isMissedBan(previous: ClerkStatus, state: ClerkState, timestamp: number): boolean {
  return state === "banned" && previous.state === "active" && previous.revokedAt < timestamp && timestamp < previous.timestamp;
}

export class OwnerDO extends RelayOwner {
  private cleaning = false;

  async applyClerkChange(account: string, state: ClerkState, timestamp: number) {
    if (this.cleaning) throw new Error("Account clean-up in progress");
    this.cleaning = true;
    try {
      const previous = this.clerkStatus();
      if (previous.pending) await this.clearAccess(account);
      else if (previous.state === "deleted" && state === "deleted") this.deleteAccountData();
      if (previous.state === "deleted") return;
      if (isMissedBan(previous, state, timestamp)) {
        this.ctx.storage.kv.put(OwnerKey.ClerkStatus, { ...previous, pending: true, revokedAt: previous.timestamp });
        return await this.clearAccess(account);
      }
      if (timestamp < previous.timestamp && state !== "deleted") return;
      if (timestamp === previous.timestamp && (state === previous.state || state === "active")) return;
      const pending = state !== "active";
      const revokedAt = pending ? Date.now() : previous.revokedAt;
      this.ctx.storage.kv.put(OwnerKey.ClerkStatus, { state, timestamp, pending, revokedAt });
      if (pending) await this.clearAccess(account);
    } finally {
      this.cleaning = false;
    }
  }

  private async clearAccess(account: string) {
    if (this.clerkStatus().state === "deleted") this.deleteAccountData();
    this.ctx.storage.kv.delete(OwnerKey.EnrolGrant);
    for (const id of this.listAgentSets()) {
      const set = this.env.AGENT_SET.get(this.env.AGENT_SET.idFromName(id));
      await set.disconnect(account);
      if (await set.findSummary(account) !== null) throw new Error("Agent connection not ended yet");
      this.deleteAgentSet(id);
    }
    for (const phone of this.listPhones()) {
      await this.env.PHONE.get(this.env.PHONE.idFromName(phone)).releaseRevokedOwner(account, this.clerkStatus().state === "deleted");
      await this.removePhone(phone);
    }
    this.ctx.storage.kv.put(OwnerKey.ClerkStatus, { ...this.clerkStatus(), pending: false });
  }

  findTier(): Tier {
    return toAccountTier(this.findSubscriptions());
  }

  applyTierChange(change: TierChange): TierChangeOutcome {
    const decision = decideSubscriptions(this.findSubscriptions(), change);
    if (isSubscriptionsChanged(decision.outcome)) this.ctx.storage.kv.put(SUBSCRIPTIONS, decision.subscriptions);
    return decision.outcome;
  }

  private findSubscriptions(): Subscriptions {
    const stored = parseStoredSubscriptions(this.ctx.storage.kv.get<unknown>(SUBSCRIPTIONS));
    if (stored.kind === "unreadable") console.warn("Stored subscriptions unreadable; the account counts as free");
    return stored.kind === "subscriptions" ? stored.subscriptions : NO_SUBSCRIPTIONS;
  }
}
