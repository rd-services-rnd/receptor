import { ID_RE, isJsonObject } from "../shared/logic.ts";

const QUESTIONS = "questions";
const CHECK_EVERY_MS = 45_000;
const CLAIM_MS = 30_000;

export interface Question {
  nonce: string;
  phoneId: string;
  endsAtMs: number;
  sealed: string | null;
  nextCheckAtMs: number;
  claimedUntilMs: number;
  isAddition?: true;
}

export class SetQuestions {
  constructor(private readonly kv: SyncKvStorage) {}

  list(): Question[] {
    const value = this.kv.get<unknown>(QUESTIONS);
    if (value === undefined) return [];
    if (!Array.isArray(value) || !value.every(isQuestion)) throw new Error("Unreadable phone questions");
    const nowMs = Date.now();
    return value.filter(({ endsAtMs }) => nowMs < endsAtMs);
  }

  isOpen(nonce: string): boolean {
    return this.list().some((question) => question.nonce === nonce);
  }

  isAsked(phoneId: string): boolean {
    return this.list().some((question) => question.phoneId === phoneId);
  }

  listDue(): Question[] {
    const nowMs = Date.now();
    return this.list().filter(({ sealed, nextCheckAtMs }) => sealed !== null && nowMs >= nextCheckAtMs);
  }

  findNextCheckMs(): number | null {
    const times = this.list().filter(({ sealed, isAddition }) => sealed !== null || isAddition).map(({ nextCheckAtMs }) => nextCheckAtMs);
    return times.length === 0 ? null : Math.min(...times);
  }

  save({ nonce, phoneId, endsAtMs, sealed }: Pick<Question, "nonce" | "phoneId" | "endsAtMs" | "sealed">): void {
    const question = { nonce, phoneId, endsAtMs, sealed, nextCheckAtMs: Date.now() + CHECK_EVERY_MS, claimedUntilMs: 0 };
    this.put([...this.list().filter((each) => each.nonce !== nonce), question]);
  }

  saveAddition({ nonce, phoneId, endsAtMs }: Pick<Question, "nonce" | "phoneId" | "endsAtMs">): void {
    const others = this.list().filter((each) => !each.isAddition || each.phoneId !== phoneId);
    this.put([...others, { nonce, phoneId, endsAtMs, sealed: null, nextCheckAtMs: endsAtMs, claimedUntilMs: 0, isAddition: true }]);
  }

  postpone(nonce: string): void {
    this.put(this.list().map((each) => each.nonce === nonce ? { ...each, nextCheckAtMs: Date.now() + CHECK_EVERY_MS } : each));
  }

  claim(nonce: string): boolean {
    const nowMs = Date.now();
    const questions = this.list();
    if (!questions.some((each) => each.nonce === nonce && nowMs >= each.claimedUntilMs)) return false;
    this.put(questions.map((each) => each.nonce === nonce ? { ...each, claimedUntilMs: nowMs + CLAIM_MS } : each));
    return true;
  }

  release(nonce: string): void {
    this.put(this.list().map((each) => each.nonce === nonce ? { ...each, claimedUntilMs: 0 } : each));
  }

  delete(nonce: string): void {
    this.put(this.list().filter((each) => each.nonce !== nonce));
  }

  deleteForPhone(phoneId: string): void {
    this.put(this.list().filter((each) => each.phoneId !== phoneId));
  }

  deleteAdditionFor(phoneId: string): void {
    const nowMs = Date.now();
    this.put(this.list().filter((each) => !each.isAddition || each.phoneId !== phoneId || nowMs < each.claimedUntilMs));
  }

  deleteAdditions(): void {
    this.put(this.list().filter(({ isAddition }) => !isAddition));
  }

  deleteOver(): void {
    this.put(this.list());
  }

  private put(questions: Question[]): void {
    if (questions.length > 0) this.kv.put(QUESTIONS, questions);
    else this.kv.delete(QUESTIONS);
  }
}

function isQuestion(value: unknown): value is Question {
  return isJsonObject(value) && typeof value.nonce === "string" && typeof value.phoneId === "string" && ID_RE.test(value.phoneId)
    && (value.sealed === null || typeof value.sealed === "string") && [value.endsAtMs, value.nextCheckAtMs, value.claimedUntilMs].every(Number.isSafeInteger);
}
