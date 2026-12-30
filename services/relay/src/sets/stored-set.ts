import { DurableObject } from "cloudflare:workers";
import type { Env } from "../env.ts";
import { toTime } from "../shared/logic.ts";
import { type PhoneEnding, SetEndings } from "./set-endings.ts";
import { hasLivePhone, type SetEntry, SetEntryStore, SetKey } from "./set-entry.ts";
import { SetQuestions } from "./set-questions.ts";
import { parseSetRecord, SetPhase, type SetRecord, toPhase } from "./set-record.ts";
import { isComplete, type SignIn, type Profile } from "./set-sign-ins.ts";

export interface SignInTarget {
  isSignedIn: boolean;
  lastUsedAtMs: number;
}

const RETRY_ENDINGS_MS = 30_000;
const FLOW_LIMIT_MS = 15 * 60_000;

export function canSignInAgain(phase: SetPhase): boolean {
  return phase === SetPhase.SignedIn || phase === SetPhase.Waiting || phase === SetPhase.SignedOut;
}

export class StoredSet extends DurableObject<Env> {
  protected readonly endings: SetEndings;
  protected readonly questions: SetQuestions;
  protected readonly entries: SetEntryStore;

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.endings = new SetEndings(ctx.storage.kv);
    this.questions = new SetQuestions(ctx.storage.kv);
    this.entries = new SetEntryStore(ctx.storage.kv);
  }

  protected findEntry(): SetEntry | null {
    return this.entries.find();
  }

  protected savePhones(entry: SetEntry): void {
    this.entries.savePhones(entry);
  }

  protected saveEntry(entry: SetEntry): void {
    this.entries.savePhones(entry);
    this.saveSignIns(entry.signIns);
  }

  protected saveSignIns(signIns: readonly SignIn[]): void {
    this.entries.saveSignIns(signIns);
    const record = this.getRecord();
    const ends = signIns.filter(isComplete).map(({ endsAtMs }) => endsAtMs).filter((endsAtMs) => endsAtMs !== null);
    if (record.phase === SetPhase.SignedIn && ends.length > 0) this.saveRecord({ ...record, phaseEndsAtMs: Math.max(...ends) });
  }

  protected getRecord(): SetRecord {
    return parseSetRecord(this.ctx.storage.kv.get<unknown>(SetKey.Record));
  }

  protected saveRecord(record: SetRecord): void {
    this.ctx.storage.kv.put(SetKey.Record, record);
  }

  protected enterPhase(phase: SetPhase): void {
    this.saveRecord(toPhase(this.getRecord(), phase, Date.now()));
  }

  protected isWaiting(): boolean {
    return this.getRecord().phase === SetPhase.Waiting;
  }

  protected isInUse(entry: SetEntry, signIn: SignIn): boolean {
    return hasLivePhone(entry, signIn) || (this.isWaiting() && isComplete(signIn) && signIn.grant !== null);
  }

  findFlow(account: string): string | null {
    const flow = this.ctx.storage.kv.get<unknown>(SetKey.Flow);
    return this.findEntry()?.account === account && typeof flow === "string" ? flow : null;
  }

  protected saveFlow(flow: string): void {
    this.ctx.storage.kv.put(SetKey.Flow, flow);
    this.ctx.storage.kv.put(SetKey.FlowEndsAt, Date.now() + FLOW_LIMIT_MS);
  }

  protected deleteFlow(): void {
    this.ctx.storage.kv.delete(SetKey.Flow);
    this.ctx.storage.kv.delete(SetKey.FlowEndsAt);
  }

  protected isFlowOpen(): boolean {
    const endsAtMs = toTime(this.ctx.storage.kv.get<unknown>(SetKey.FlowEndsAt));
    return endsAtMs !== null && Date.now() < endsAtMs;
  }

  findProfile(account: string): Profile | null {
    const entry = this.findEntry();
    return entry?.account === account ? entry.signIns[0]?.profile ?? null : null;
  }

  async findSignInTarget(account: string): Promise<SignInTarget | null> {
    if (!this.findProfile(account)) return null;
    const { phase, lastUsedAtMs } = this.getRecord();
    if (!canSignInAgain(phase)) return null;
    return { isSignedIn: phase === SetPhase.SignedIn, lastUsedAtMs: lastUsedAtMs ?? 0 };
  }

  protected async deliverEndings(): Promise<void> {
    await this.armAlarm();
    for (const ending of this.endings.list()) await this.deliverEnding(ending);
    try {
      await this.deleteWhenEnded();
    } catch {
      console.warn("Ended agent connection not deleted; it will be tried again");
    }
  }

  protected async deliverEnding(ending: PhoneEnding): Promise<void> {
    try {
      await this.env.PHONE.get(this.env.PHONE.idFromName(ending.phoneId)).queueEnding(ending.ref, ending.kind);
      this.endings.delete(ending);
    } catch {
      console.warn("Connection ending not delivered; it will be tried again");
    }
  }

  private async deleteWhenEnded(): Promise<void> {
    const entry = this.findEntry();
    if (!entry || this.getRecord().phase !== SetPhase.Ending || this.endings.list().length > 0) return;
    const { name } = this.ctx.id;
    if (name === undefined) throw new Error("Agent connection opened without its id");
    await this.env.OWNER.get(this.env.OWNER.idFromName(entry.account)).deleteAgentSet(name);
    await this.ctx.storage.deleteAll();
  }

  protected listExpiring({ signIns }: SetEntry): SignIn[] {
    const { phase } = this.getRecord();
    return signIns.filter((signIn) => phase === SetPhase.SignedIn || (phase !== SetPhase.Ending && !isComplete(signIn)));
  }

  protected async armAlarm(): Promise<void> {
    const { phase, phaseEndsAtMs } = this.getRecord();
    const retryAtMs = Date.now() + RETRY_ENDINGS_MS;
    if (phase === SetPhase.Ending) return this.ctx.storage.setAlarm(retryAtMs);
    const entry = this.findEntry();
    const signInEnds = entry === null ? [] : this.listExpiring(entry).map(({ endsAtMs }) => endsAtMs);
    const times = [this.endings.list().length > 0 ? retryAtMs : null, phaseEndsAtMs, this.questions.findNextCheckMs(), ...signInEnds];
    const due = times.filter((timeMs) => timeMs !== null);
    await this.ctx.storage.setAlarm(Math.min(...due));
  }
}
