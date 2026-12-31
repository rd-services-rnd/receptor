import { isGrantRef } from "../owner/connection-ref.ts";
import { NarrowKind } from "../owner/narrow-command.ts";
import type { PhoneListing } from "../phone/connection-listing.ts";
import { buildEndings, type EndingKind, type OrderedEnding, type PhoneEnding } from "./set-endings.ts";
import { isAnyoneSignedIn, listUsable, type SetEntry, settle } from "./set-entry.ts";
import { isAllowed, isSignedOut, type Member, toSignedOut } from "./set-members.ts";
import { addPhoneFacts, buildSetRecord, isPhaseOver, type PhoneFacts, SetPhase, type SetRecord } from "./set-record.ts";
import { isComplete, isOver, type SignIn } from "./set-sign-ins.ts";
import { StoredSet } from "./stored-set.ts";

export interface MemberSummary {
  phoneId: string;
  name: string;
  device: string;
  connectionRef: string | null;
  isSignedOut: boolean;
}

export interface SignInSummary {
  id: string;
  signedInAtMs: number | null;
  lastUsedAtMs: number | null;
  phoneIds: string[];
}

export interface SetSummary extends SetRecord {
  members: MemberSummary[];
  signIns: SignInSummary[];
  endings: PhoneEnding[];
}

export class SetLifecycle extends StoredSet {
  protected deleteFlowUnlessJoining({ signIns }: SetEntry): void {
    if (signIns.every(isComplete)) this.deleteFlow();
  }

  async create(account: string, clientId: string): Promise<boolean> {
    if (!account || this.findEntry()) return false;
    this.saveRecord(buildSetRecord(clientId, Date.now()));
    this.saveEntry({ account, members: [], reads: { running: [], pending: {} }, signIns: [] });
    await this.armAlarm();
    return true;
  }

  findSummary(account: string): SetSummary | null {
    const entry = this.findEntry();
    if (entry?.account !== account) return null;
    const members = listUsable(entry);
    const record = this.getRecord();
    const signedIn = record.phase === SetPhase.SignedIn ? entry.signIns.filter(isComplete) : [];
    const signIns = signedIn.map(({ id, signedInAtMs, lastUsedAtMs }) =>
      ({ id, signedInAtMs, lastUsedAtMs, phoneIds: members.filter((member) => isAllowed(member, id)).map(({ phoneId }) => phoneId) }));
    return { ...record, members: members.map(toMemberSummary), signIns, endings: this.endings.list() };
  }

  protected signOutEveryPhone(entry: SetEntry): void {
    if (this.isWaiting()) return this.beginEnding(entry, NarrowKind.SignOut);
    this.deleteFlow();
    this.endings.add(buildEndings(entry.members.filter((member) => !isSignedOut(member)), NarrowKind.SignOut));
    this.enterSignedOut();
    const { entry: kept } = settle({ ...entry, signIns: listKeptWithoutAccess(entry) });
    this.saveEntry({ ...kept, members: kept.members.map(toSignedOut) });
  }

  protected enterSignedOutWhenNobodyIsSignedIn(): void {
    const entry = this.findEntry();
    if (entry && this.getRecord().phase === SetPhase.SignedIn && !isAnyoneSignedIn(entry)) this.enterSignedOut();
  }

  private enterSignedOut(): void {
    this.questions.deleteAdditions();
    this.enterPhase(SetPhase.SignedOut);
  }

  private beginEnding(entry: SetEntry, kind: EndingKind): void {
    this.deleteFlow();
    this.endings.add(buildEndings(entry.members, kind));
    this.enterPhase(SetPhase.Ending);
    this.saveEntry({ ...entry, members: [], signIns: listKeptWithoutAccess(entry) });
  }

  protected endSignIns(entry: SetEntry, ended: readonly SignIn[], kind: EndingKind): PhoneEnding[] {
    const settled = settle({ ...entry, signIns: entry.signIns.filter((signIn) => !ended.includes(signIn)) });
    const told = kind === NarrowKind.Revoke ? settled.left : settled.left.filter((member) => !isSignedOut(member));
    const endings = [...buildEndings(told, kind), ...buildEndings(settled.lost, NarrowKind.SignOut)];
    this.endings.add(endings);
    this.saveEntry(settled.entry);
    this.enterSignedOutWhenNobodyIsSignedIn();
    return endings;
  }

  async signOutSignIn(account: string, signInId: string): Promise<OrderedEnding[] | null> {
    const entry = this.findEntry();
    if (entry?.account !== account || this.getRecord().phase !== SetPhase.SignedIn) return null;
    const signIn = entry.signIns.find((each) => each.id === signInId && isComplete(each));
    if (signIn === undefined) return null;
    if (entry.signIns.filter(isComplete).length === 1) return this.disconnect(account);
    return this.order(this.endSignIns(entry, [signIn], NarrowKind.Revoke));
  }

  async disconnect(account: string): Promise<OrderedEnding[] | null> {
    const entry = this.findEntry();
    if (entry?.account !== account) return null;
    if (this.getRecord().phase !== SetPhase.Ending) this.beginEnding(entry, NarrowKind.Revoke);
    return this.order(this.endings.list());
  }

  private async order(endings: PhoneEnding[]): Promise<OrderedEnding[]> {
    await this.deliverEndings();
    const left = this.endings.list();
    return endings.map((ending) => ({ ...ending, isQueued: !left.some(({ phoneId, ref }) => phoneId === ending.phoneId && ref === ending.ref) }));
  }

  async removeReplacedPhone(account: string, phoneId: string): Promise<OrderedEnding[] | null> {
    const entry = this.findEntry();
    const isOnlyPhone = entry?.account === account && listUsable(entry).every((member) => member.phoneId === phoneId);
    if (isOnlyPhone && this.getRecord().phase === SetPhase.SignedIn) this.enterPhase(SetPhase.Waiting);
    return this.removePhone(account, phoneId);
  }

  private isLastPhone(entry: SetEntry, member: Member): boolean {
    return !this.isWaiting() && listUsable(entry).every((each) => each === member);
  }

  async removePhone(account: string, phoneId: string, connectionRef?: string): Promise<OrderedEnding[] | null> {
    const entry = this.findEntry();
    if (entry?.account !== account) return null;
    const removed = entry.members.find((member) => member.phoneId === phoneId && (connectionRef === undefined || member.connectionRef === connectionRef));
    if (!removed) {
      this.questions.deleteForPhone(phoneId);
      const unfinished = this.endings.list().filter((ending) => ending.phoneId === phoneId && (connectionRef === undefined || ending.ref === connectionRef));
      return unfinished.length === 0 ? null : this.order(unfinished);
    }
    if (this.isLastPhone(entry, removed)) return this.disconnect(account);
    const endings = buildEndings([removed], NarrowKind.Revoke);
    this.endings.add(endings);
    this.dropMember(entry, phoneId);
    return this.order(endings);
  }

  async dropMemberEndedOnPhone(account: string, phoneId: string, ref: string): Promise<boolean> {
    const entry = this.findEntry();
    const ended = entry?.account === account ? entry.members.find((member) => member.phoneId === phoneId && member.connectionRef === ref) : undefined;
    if (!entry || ended === undefined || this.questions.isAsked(phoneId)) return false;
    this.dropMember(entry, phoneId);
    if (this.isLastPhone(entry, ended)) this.beginEnding({ ...entry, members: entry.members.filter((member) => member !== ended) }, NarrowKind.Revoke);
    await this.deliverEndings();
    return true;
  }

  async compareWithPhone(account: string, phoneId: string, { connections, askedAtMs }: PhoneListing): Promise<string | null> {
    const entry = this.findEntry();
    const member = entry?.members.find((item) => item.phoneId === phoneId);
    if (!member?.connectionRef || entry?.account !== account) return null;
    const listed = connections.find(({ ref }) => ref === member.connectionRef);
    if (listed) {
      this.savePhoneFacts(listed);
      return this.isCollected(entry, member) ? listed.ref : null;
    }
    if (this.isFlowOpen() || !isGrantRef(member.connectionRef) || member.joinedAtMs >= askedAtMs) return null;
    console.warn("Dropped a connection its phone had ended");
    await this.dropMemberEndedOnPhone(account, phoneId, member.connectionRef);
    return null;
  }

  private isCollected({ signIns }: SetEntry, member: Member): boolean {
    const newest = signIns.filter(({ id }) => isAllowed(member, id)).at(-1);
    return this.getRecord().phase === SetPhase.SignedIn && !this.isFlowOpen() && newest !== undefined && isComplete(newest);
  }

  private savePhoneFacts(facts: PhoneFacts): void {
    const record = this.getRecord();
    const next = addPhoneFacts(record, facts, Date.now());
    if (JSON.stringify(next) !== JSON.stringify(record)) this.saveRecord(next);
  }

  private dropMember(entry: SetEntry, phoneId: string): void {
    this.deleteFlowUnlessJoining(entry);
    const kept = { ...entry, members: entry.members.filter((member) => member.phoneId !== phoneId) };
    this.questions.deleteForPhone(phoneId);
    this.saveEntry(settle(kept).entry);
    this.enterSignedOutWhenNobodyIsSignedIn();
  }

  protected async signOutMember(entry: SetEntry, member: Member): Promise<void> {
    this.deleteFlowUnlessJoining(entry);
    this.savePhones({ ...entry, members: entry.members.map((each) => each === member ? toSignedOut(each) : each) });
    this.endings.add(buildEndings([member], NarrowKind.SignOut));
    this.enterSignedOutWhenNobodyIsSignedIn();
    await this.deliverEndings();
  }

  async abandonSignIn(account: string): Promise<void> {
    const entry = this.findEntry();
    if (entry?.account !== account || this.getRecord().phase !== SetPhase.SigningIn) return;
    this.beginEnding(entry, NarrowKind.SignOut);
    await this.deliverEndings();
  }

  async alarm(): Promise<void> {
    const entry = this.findEntry();
    if (!entry) return;
    this.questions.deleteOver();
    this.endWhatIsOver(entry, Date.now());
    await this.deliverEndings();
  }

  protected endWhatIsOver(entry: SetEntry, nowMs: number): void {
    const record = this.getRecord();
    const over = this.listExpiring(entry).filter((signIn) => isOver(signIn, nowMs));
    const isEveryoneOver = entry.signIns.filter(isComplete).every((signIn) => over.includes(signIn));
    if (record.phase === SetPhase.SignedIn && isEveryoneOver) this.signOutEveryPhone(entry);
    else if (record.phase !== SetPhase.SignedIn && isPhaseOver(record, nowMs)) this.beginEnding(entry, NarrowKind.SignOut);
    else if (over.length > 0) this.endSignIns(entry, over, NarrowKind.SignOut);
  }
}

function listKeptWithoutAccess({ signIns }: SetEntry): SignIn[] {
  return signIns.slice(0, 1).map((signIn) => ({ ...signIn, grant: null, retry: null, endsAtMs: null }));
}

function toMemberSummary(member: Member): MemberSummary {
  const { phoneId, name, device, connectionRef } = member;
  return { phoneId, name, device, connectionRef: connectionRef ?? null, isSignedOut: isSignedOut(member) };
}
