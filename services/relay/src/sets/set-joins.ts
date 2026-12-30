import { ACCOUNT_PHONES_MAX } from "../owner/account-phones.ts";
import { CONNECTION_REF } from "../owner/connection-ref.ts";
import { NarrowKind } from "../owner/narrow-command.ts";
import { randomHex } from "../shared/logic.ts";
import type { PhoneEnding } from "./set-endings.ts";
import { hasLivePhone, type SetEntry } from "./set-entry.ts";
import { SetLifecycle } from "./set-lifecycle.ts";
import { canSignInAgain } from "./stored-set.ts";
import { buildHandle, isAllowed, type Member, type PhoneIssue, toIssued } from "./set-members.ts";
import type { Question } from "./set-questions.ts";
import { carryLatestRead } from "./set-reads.ts";
import { addSignIn, SetPhase } from "./set-record.ts";
import {
  buildFirstSignIn, buildJoiningSignIn, isComplete, listOverLimit, type Profile, type RenewalRetry, type SignIn, SignInStage, toCompleted, toRenewed, UNFINISHED_SIGN_IN_ID,
} from "./set-sign-ins.ts";

const JOIN_LIMIT_MS = 15 * 60_000;
const EXCHANGE_LIMIT_MS = 2 * 60_000;
const RETRY_MS = 60_000;
const MEMBERSHIP_BYTES = 16;

export interface Recipient {
  id: string;
  publicKey: string | null;
}

export interface NamedPhone {
  phoneId: string;
  name: string;
}

interface PreviousMembers {
  known: Member | null;
  replaced: Member | null;
}

export type RenewalReplay = Pick<RenewalRetry, "sealed"> & { accessHash: string };

export class SetJoins extends SetLifecycle {
  async startJoin(account: string, flow: string, profile: Profile): Promise<boolean> {
    if (!this.findProfile(account)) return false;
    if (!canSignInAgain(this.getRecord().phase)) return false;
    this.endOpenJoin();
    const entry = this.getEntry();
    this.saveSignIns([...entry.signIns, buildJoiningSignIn(profile, Date.now() + JOIN_LIMIT_MS)]);
    this.saveFlow(flow);
    await this.deliverEndings();
    return true;
  }

  private getEntry(): SetEntry {
    const entry = this.findEntry();
    if (entry === null) throw new Error("Agent connection missing");
    return entry;
  }

  private endOpenJoin(): void {
    const entry = this.getEntry();
    const open = entry.signIns.filter(({ stage }) => stage === SignInStage.Approving);
    if (open.length > 0) this.endSignIns(entry, open, NarrowKind.SignOut);
  }

  async startAddition(account: string, flow: string): Promise<boolean> {
    const entry = this.findEntry();
    if (entry?.account !== account || !entry.signIns[0]?.grant) return false;
    this.endOpenJoin();
    this.saveFlow(flow);
    await this.deliverEndings();
    return true;
  }

  cancelAddition(account: string, expected: string): boolean {
    if (!this.findProfile(account) || this.findFlow(account) !== expected) return false;
    this.deleteFlow();
    return true;
  }

  advance(account: string, expected: string | null, next: string): boolean {
    if (this.findEntry()?.account !== account || this.findFlow(account) !== expected || (!expected && this.findProfile(account))) return false;
    this.saveFlow(next);
    return true;
  }

  listPhoneIds(account: string, signInId: string | null): string[] {
    const entry = this.findEntry();
    if (entry?.account !== account) return [];
    return entry.members.filter((member) => signInId === null || isAllowed(member, signInId)).map(({ phoneId }) => phoneId);
  }

  async saveQuestion(question: Pick<Question, "nonce" | "phoneId" | "endsAtMs" | "sealed">): Promise<void> {
    if (!this.findEntry()) return;
    this.questions.save(question);
    await this.armAlarm();
  }

  dropQuestion(nonce: string): void {
    this.questions.delete(nonce);
  }

  claimAnswer(nonce: string): boolean {
    return this.questions.claim(nonce);
  }

  releaseAnswer(nonce: string): void {
    this.questions.release(nonce);
  }

  listRecipients(phoneId: string, joiningId: string | null): Recipient[] {
    const entry = this.findEntry();
    if (!entry) return [];
    if (entry.signIns.length === 0) return [{ id: UNFINISHED_SIGN_IN_ID, publicKey: null }];
    const member = entry.members.find((each) => each.phoneId === phoneId);
    const isSignedOut = this.getRecord().phase === SetPhase.SignedOut;
    const isRecipient = (signIn: SignIn) => {
      if (signIn.id === joiningId) return true;
      if (member === undefined) return joiningId === null && isComplete(signIn);
      return isAllowed(member, signIn.id) && !(isSignedOut && isComplete(signIn));
    };
    return entry.signIns.filter(isRecipient).map(toRecipient);
  }

  listAdditionRecipients(phoneId: string): Recipient[] {
    const entry = this.findEntry();
    const member = entry?.members.find((each) => each.phoneId === phoneId);
    const isRecipient = (signIn: SignIn) => isComplete(signIn) || (member !== undefined && isAllowed(member, signIn.id));
    return entry?.signIns.filter(isRecipient).map(toRecipient) ?? [];
  }

  async land(account: string, joiningId: string, nonce: string, phone: NamedPhone, issue: PhoneIssue): Promise<boolean> {
    this.questions.delete(nonce);
    this.questions.deleteAdditionFor(phone.phoneId);
    const entry = this.findEntry();
    const member = entry?.members.find(({ phoneId }) => phoneId === phone.phoneId);
    const isJoining = entry?.signIns.some(({ id, stage }) => id === joiningId && stage === SignInStage.Approving) ?? false;
    const isRoomLeft = member !== undefined || (entry?.members.length ?? 0) < ACCOUNT_PHONES_MAX;
    const allowedIds = entry?.signIns.map(({ id }) => id).filter((id) => (isJoining && id === joiningId) || (member !== undefined && isAllowed(member, id))) ?? [];
    if (entry?.account !== account || !isRoomLeft || !allowedIds.some((id) => issue.seals[id])) {
      await this.signOutAbandoned(phone.phoneId, issue.connectionRef);
      return false;
    }
    const known = member ?? buildMember(entry, phone);
    const landed = { ...toIssued(known, issue, allowedIds), name: phone.name, joinedAtMs: Date.now() };
    const members = member === undefined ? [...entry.members, landed] : entry.members.map((each) => each === member ? landed : each);
    this.savePhones({ ...entry, members, reads: carryLatestRead(entry.reads, landed.phoneId) });
    await this.armAlarm();
    return isJoining;
  }

  approve(account: string, expected: string, next: string, phone: NamedPhone, issue: PhoneIssue, deadlineMs: number, isMoreToAdd: boolean): boolean {
    if (Date.now() >= deadlineMs || this.findFlow(account) !== expected || this.add(account, phone, issue) === null) return false;
    if (!isMoreToAdd && this.findProfile(account)) this.deleteFlow();
    else this.saveFlow(next);
    return true;
  }

  add(account: string, phone: NamedPhone, issue: PhoneIssue): string | null {
    const entry = this.findEntry();
    if (entry?.account !== account || entry.members.length >= ACCOUNT_PHONES_MAX || entry.members.some(({ phoneId }) => phoneId === phone.phoneId)) return null;
    const member = this.buildAdded(entry, { known: null, replaced: null }, phone, issue);
    if (member === null) return null;
    this.questions.deleteAdditionFor(phone.phoneId);
    this.savePhones({ ...entry, members: [...entry.members, member], reads: carryLatestRead(entry.reads, member.phoneId) });
    if (this.isWaiting()) this.endWait(entry);
    return member.device;
  }

  protected buildAdded(entry: SetEntry, { known, replaced }: PreviousMembers, phone: NamedPhone, issue: PhoneIssue): Member | null {
    const isInherited = (signIn: SignIn) => isComplete(signIn) && (known === null || (replaced !== null && isAllowed(replaced, signIn.id)));
    const allowed = entry.signIns.filter((signIn) => isInherited(signIn) || (known !== null && isAllowed(known, signIn.id)));
    const allowedIds = entry.signIns.length === 0 ? [UNFINISHED_SIGN_IN_ID] : allowed.map(({ id }) => id);
    const member = toIssued(known === null ? buildMember(entry, phone) : { ...known, name: phone.name, joinedAtMs: Date.now() }, issue, allowedIds);
    const isUsable = Object.values(member.seals).some((seal) => seal !== null) && (issue.connectionRef === undefined || CONNECTION_REF.test(issue.connectionRef));
    return isUsable ? member : null;
  }

  private endWait({ signIns }: SetEntry): void {
    this.enterPhase(SetPhase.SignedIn);
    this.saveSignIns(signIns);
  }

  async signOutAbandoned(phoneId: string, ref: string | undefined): Promise<void> {
    if (ref === undefined) return;
    const ending: PhoneEnding = { phoneId, ref, kind: NarrowKind.SignOut };
    const entry = this.findEntry();
    if (entry?.members.some(({ connectionRef }) => connectionRef === ref)) return;
    if (!entry) return this.deliverEnding(ending);
    this.endings.add([ending]);
    await this.deliverEndings();
  }

  finish(account: string, expected: string, codeHash: string, profile: Profile): boolean {
    const entry = this.findEntry();
    if (this.findProfile(account) || this.findFlow(account) !== expected || !entry?.members.length) return false;
    this.deleteFlow();
    const first = buildFirstSignIn(profile, codeHash);
    this.saveEntry({ ...entry, members: entry.members.map((member) => toFinished(member, first.id)), signIns: [first] });
    return true;
  }

  async finishJoin(account: string, expected: string, signInId: string, codeHash: string): Promise<boolean> {
    const entry = this.findEntry();
    const joining = entry?.signIns.find(({ id, stage }) => id === signInId && stage === SignInStage.Approving);
    if (!entry || this.findFlow(account) !== expected || joining === undefined || !hasLivePhone(entry, { ...joining, grant: codeHash })) return false;
    this.deleteFlow();
    const approved = { ...joining, stage: SignInStage.Approved, grant: codeHash, endsAtMs: Date.now() + EXCHANGE_LIMIT_MS };
    this.saveSignIns(entry.signIns.map((signIn) => signIn === joining ? approved : signIn));
    await this.armAlarm();
    return true;
  }

  async rotate(previous: string, next: string, replay: RenewalReplay | null, generation: string): Promise<boolean | { sealed: string; ageMs: number }> {
    const entry = this.findEntry();
    const signIn = entry?.signIns.find(({ profile }) => profile.generation === generation);
    if (!entry || signIn === undefined || !this.isInUse(entry, signIn)) return false;
    if (this.getRecord().phase === SetPhase.SignedOut && isComplete(signIn)) return false;
    if (signIn.grant !== previous) return replay === null ? false : this.answerUsedRenewal(entry, signIn, previous);
    if (isComplete(signIn) && this.getRecord().phase !== SetPhase.SigningIn) {
      this.renewSignIn(entry, signIn, next, replay && { ...replay, hash: previous, issuedMs: Date.now() });
      return true;
    }
    this.completeSignIn(entry, signIn, next);
    await this.deliverEndings();
    return true;
  }

  private async answerUsedRenewal(entry: SetEntry, signIn: SignIn, used: string): Promise<false | { sealed: string; ageMs: number }> {
    const { retry } = signIn;
    const ageMs = Date.now() - (retry?.issuedMs ?? 0);
    if (retry?.hash === used && ageMs >= 0 && ageMs < RETRY_MS) return { sealed: retry.sealed, ageMs };
    if (entry.signIns.filter(isComplete).length === 1) this.signOutEveryPhone(entry);
    else this.endSignIns(entry, [signIn], NarrowKind.SignOut);
    await this.deliverEndings();
    return false;
  }

  private renewSignIn(entry: SetEntry, signIn: SignIn, grant: string, retry: RenewalRetry | null): void {
    const nowMs = Date.now();
    if (!this.isWaiting()) this.enterPhase(SetPhase.SignedIn);
    this.saveSignIns(entry.signIns.map((each) => each === signIn ? toRenewed(signIn, grant, retry, nowMs) : each));
  }

  private completeSignIn(entry: SetEntry, signIn: SignIn, grant: string): void {
    const nowMs = Date.now();
    const isReplacing = this.getRecord().phase === SetPhase.SignedOut;
    const completed = toCompleted(signIn, grant, nowMs);
    const signIns = entry.signIns.map((each) => each === signIn ? completed : each);
    const ended = isReplacing ? signIns.filter((each) => isComplete(each) && each !== completed) : listOverLimit(signIns, completed);
    this.enterPhase(SetPhase.SignedIn);
    this.saveRecord(addSignIn(this.getRecord(), nowMs));
    this.endSignIns({ ...entry, signIns }, ended, isReplacing ? NarrowKind.Revoke : NarrowKind.SignOut);
  }
}

function toRecipient({ id, profile: { publicKey } }: SignIn): Recipient {
  return { id, publicKey };
}

function toFinished(member: Member, signInId: string): Member {
  return { ...member, seals: { [signInId]: member.seals[UNFINISHED_SIGN_IN_ID] ?? null } };
}

function buildMember({ members }: SetEntry, { phoneId, name }: NamedPhone): Member {
  return { phoneId, name, device: buildHandle(name, members), membership: randomHex(MEMBERSHIP_BYTES), joinedAtMs: Date.now(), access: { kind: "signed_out" }, seals: {} };
}
