import { ACCOUNT_PHONES_MAX } from "../owner/account-phones.ts";
import { NarrowKind } from "../owner/narrow-command.ts";
import { PhoneAgentsRefusal } from "../shared/phone-agents-refusal.ts";
import { buildEndings } from "./set-endings.ts";
import { listUsable, type SetEntry, settle } from "./set-entry.ts";
import { type NamedPhone, SetJoins } from "./set-joins.ts";
import { isSignedOut, type Member, type PhoneIssue } from "./set-members.ts";
import { carryLatestRead } from "./set-reads.ts";
import { SetPhase } from "./set-record.ts";

export interface PhoneAddition {
  nonce: string;
  phoneId: string;
  replaces: string | null;
}

export type OpenedAddition = { kind: "opened"; client: string; replaces: string | null } | { kind: "refused"; refusal: PhoneAgentsRefusal };

export type FinishedAddition = { kind: "added"; device: string } | { kind: "refused"; refusal: PhoneAgentsRefusal };

interface PossibleAddition {
  entry: SetEntry;
  own: Member | null;
  replaced: Member | null;
}

export class SetAdditions extends SetJoins {
  private findPossible(account: string, phoneId: string, replaces: Partial<Pick<Member, "device" | "membership">> | null): PossibleAddition | PhoneAgentsRefusal {
    const entry = this.findEntry();
    if (entry?.account !== account) return PhoneAgentsRefusal.AgentGone;
    const { phase } = this.getRecord();
    if (phase === SetPhase.SignedOut) return PhoneAgentsRefusal.SignedOut;
    if (phase !== SetPhase.SignedIn && phase !== SetPhase.Waiting) return PhoneAgentsRefusal.AgentGone;
    const own = entry.members.find((member) => member.phoneId === phoneId) ?? null;
    if (own !== null && !listUsable(entry).includes(own)) return PhoneAgentsRefusal.TryLater;
    if (own !== null && !isSignedOut(own)) return PhoneAgentsRefusal.AlreadyAdded;
    const isReplaced = ({ device, membership }: Member) => device === replaces?.device || membership === replaces?.membership;
    const replaced = entry.members.find((member) => member !== own && isReplaced(member)) ?? null;
    if (replaces !== null && replaced === null) return PhoneAgentsRefusal.UnknownDevice;
    const isRoomLeft = own !== null || replaced !== null || entry.members.length < ACCOUNT_PHONES_MAX;
    return isRoomLeft ? { entry, own, replaced } : PhoneAgentsRefusal.Full;
  }

  openPhoneAddition(account: string, { nonce, phoneId }: Pick<PhoneAddition, "nonce" | "phoneId">, device: string | null, endsAtMs: number): OpenedAddition {
    const possible = this.findPossible(account, phoneId, device === null ? null : { device });
    const client = this.findProfile(account)?.client;
    if (typeof possible === "string") return { kind: "refused", refusal: possible };
    if (client === undefined) return { kind: "refused", refusal: PhoneAgentsRefusal.AgentGone };
    this.questions.saveAddition({ nonce, phoneId, endsAtMs });
    return { kind: "opened", client, replaces: possible.replaced?.membership ?? null };
  }

  claimPhoneAddition(account: string, { nonce, phoneId, replaces }: PhoneAddition): PhoneAgentsRefusal | null {
    const possible = this.findPossible(account, phoneId, replaces === null ? null : { membership: replaces });
    if (typeof possible === "string") {
      if (possible !== PhoneAgentsRefusal.TryLater) this.questions.delete(nonce);
      return possible;
    }
    if (!this.questions.isOpen(nonce)) return PhoneAgentsRefusal.Expired;
    return this.questions.claim(nonce) ? null : PhoneAgentsRefusal.TryLater;
  }

  async finishPhoneAddition(account: string, { nonce, replaces }: PhoneAddition, phone: NamedPhone, issue: PhoneIssue): Promise<FinishedAddition> {
    const possible = this.findPossible(account, phone.phoneId, replaces === null ? null : { membership: replaces });
    const isOpen = this.questions.isOpen(nonce);
    this.questions.delete(nonce);
    const device = isOpen && typeof possible !== "string" ? this.addOrReplace(possible, phone, issue) : null;
    if (device === null) {
      await this.signOutAbandoned(phone.phoneId, issue.connectionRef);
      return { kind: "refused", refusal: typeof possible === "string" ? possible : PhoneAgentsRefusal.Expired };
    }
    await this.deliverEndings();
    return { kind: "added", device };
  }

  private addOrReplace({ entry, own, replaced }: PossibleAddition, phone: NamedPhone, issue: PhoneIssue): string | null {
    const others = entry.members.filter((member) => member !== own && member !== replaced);
    const added = this.buildAdded({ ...entry, members: others }, own, phone, issue);
    if (added === null) return null;
    if (replaced !== null) {
      this.deleteFlowUnlessJoining(entry);
      this.questions.deleteForPhone(replaced.phoneId);
      this.endings.add(buildEndings([replaced], NarrowKind.Revoke));
    }
    const next = settle({ ...entry, members: [...others, added], reads: carryLatestRead(entry.reads, added.phoneId) }).entry;
    if (this.isWaiting()) this.enterPhase(SetPhase.SignedIn);
    this.saveEntry(next);
    return added.device;
  }
}
