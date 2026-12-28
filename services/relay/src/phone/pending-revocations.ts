import { PhoneResult } from "../api/owner-api.ts";
import { findDisconnect } from "./retired-disconnect.ts";
import { REQUEST_ID_BYTES } from "../gateway/gateway-binary.ts";
import { buildRequestFrames, type GatewayReplyFrame } from "../gateway/gateway-frame.ts";
import { NARROW_PATH } from "../gateway/gateway-path.ts";
import { JSON_TYPE } from "../shared/json-reply.ts";
import { randomHex } from "../shared/logic.ts";
import { CONNECTION_REF } from "../owner/connection-ref.ts";
import { NarrowKind, type NarrowSeq, parseNarrowResult, parseNarrowSigningKey, signNarrowCommand, type NarrowEnv } from "../owner/narrow-command.ts";
import { StorageKey } from "../storage/storage-key.ts";

const SIGN_OUT = NarrowKind.SignOut + ":";

function toCommand(value: string) {
  return value.startsWith(SIGN_OUT) ? { kind: NarrowKind.SignOut, ref: value.slice(SIGN_OUT.length) } as const
    : { kind: NarrowKind.Revoke, ref: value } as const;
}

const RETRY_DELAYS_MS = [5000, 10000, 20000];
const RESULT_WAIT_MS = 8000;

type Delivery = { socket: WebSocket; id: string; ref: string; body?: string };

export class PendingRevocations {
  private current?: Delivery;
  private readonly sent = new Map<string, Delivery>();
  private timer: ReturnType<typeof setTimeout> | null = null;
  private readonly waiting = new Set<string>();
  private readonly watchers = new Map<string, Set<(result: PhoneResult) => void>>();

  constructor(private storage: DurableObjectStorage, private env: NarrowEnv, private issue: () => Promise<NarrowSeq>) {}

  private refs(): string[] {
    const value = this.storage.kv.get<unknown>(StorageKey.PendingRevocations);
    if (value === undefined) return [];
    if (!Array.isArray(value) || !value.every(ref => typeof ref === "string" && CONNECTION_REF.test(toCommand(ref).ref))) {
      throw new Error("Unreadable pending revocations");
    }
    return value;
  }

  count(): number {
    return this.refs().length;
  }

  queue(ref: string, socket?: WebSocket, signOut = false) {
    if (!CONNECTION_REF.test(ref)) return false;
    if (signOut) ref = SIGN_OUT + ref;
    const refs = this.refs();
    if (!refs.includes(ref)) this.storage.kv.put(StorageKey.PendingRevocations, [...refs, ref]);
    if (socket && !this.waiting.has(ref)) {
      this.waiting.add(ref);
      if (!this.current) void this.start(socket, ref);
    }
    return true;
  }

  async waitForResult(ref: string, signOut: boolean): Promise<PhoneResult> {
    const value = signOut ? SIGN_OUT + ref : ref;
    if (!this.refs().includes(value)) return PhoneResult.Done;
    if ((await parseNarrowSigningKey(this.env)).kind !== "key") return PhoneResult.NotSetUp;
    if (!this.refs().includes(value)) return PhoneResult.Done;
    return new Promise((resolve) => {
      const watchers = this.watchers.get(value) ?? new Set();
      const finish = (result: PhoneResult) => {
        clearTimeout(timer);
        watchers.delete(finish);
        if (!watchers.size) this.watchers.delete(value);
        resolve(result);
      };
      const timer = setTimeout(() => finish(PhoneResult.NoAnswer), RESULT_WAIT_MS);
      this.watchers.set(value, watchers.add(finish));
    });
  }

  private report(value: string, result: PhoneResult): void {
    for (const finish of [...this.watchers.get(value) ?? []]) finish(result);
  }

  async confirm(ref: string) {
    const next = this.refs().filter(item => item !== ref);
    if (next.length) this.storage.kv.put(StorageKey.PendingRevocations, next);
    else {
      this.storage.kv.delete(StorageKey.PendingRevocations);
      if (this.storage.kv.get(StorageKey.Retired)) {
        this.storage.kv.delete(StorageKey.RetiredDisconnect);
        this.storage.kv.delete(StorageKey.NarrowSeq);
        await this.storage.deleteAlarm();
      }
    }
    this.waiting.delete(ref);
    this.report(ref, PhoneResult.Done);
    if (this.current?.ref === ref) await this.advance(this.current.socket);
  }

  stop(socket: WebSocket) {
    if (this.current?.socket !== socket) return;
    this.reset();
    for (const value of [...this.watchers.keys()]) this.report(value, PhoneResult.Offline);
  }

  private cancelDelivery() {
    clearTimeout(this.timer);
    this.timer = null;
    this.current = undefined;
    this.sent.clear();
  }

  reset() {
    this.cancelDelivery();
    this.waiting.clear();
  }

  async resume(socket: WebSocket) {
    this.reset();
    for (const ref of this.refs()) this.waiting.add(ref);
    await this.advance(socket);
  }

  private async advance(socket: WebSocket) {
    this.cancelDelivery();
    const [next] = this.waiting;
    if (next) await this.start(socket, next);
  }

  private async start(socket: WebSocket, ref: string, attempt = 0) {
    const item = { socket, ref, id: randomHex(REQUEST_ID_BYTES) };
    this.current = item;
    this.timer = setTimeout(() => {
      if (this.current !== item) return;
      if (attempt < RETRY_DELAYS_MS.length) {
        void this.start(socket, ref, attempt + 1);
      } else {
        this.waiting.delete(ref);
        void this.advance(socket);
      }
    }, RETRY_DELAYS_MS[Math.min(attempt, RETRY_DELAYS_MS.length - 1)]);
    try {
      await this.send(item);
    } catch {
      console.warn("Pending revoke delivery failed");
    }
  }

  private async send(item: Delivery) {
    const { socket, ref, id } = item;
    const phone = this.storage.kv.get<string>(StorageKey.Id) ?? findDisconnect(this.storage)?.id;
    const key = await parseNarrowSigningKey(this.env);
    if (this.current !== item || !phone || key.kind !== "key") return;
    const seq = await this.issue();
    if (seq.kind !== "seq") return;
    const body = await signNarrowCommand(key.key, phone, seq.seq, toCommand(ref));
    if (this.current !== item) return;
    this.sent.set(id, item);
    const headers = { accept: JSON_TYPE, "content-type": JSON_TYPE };
    for (const frame of buildRequestFrames(id, "POST", NARROW_PATH, headers, JSON.stringify(body))) socket.send(frame);
  }

  async accept(socket: WebSocket, frame: GatewayReplyFrame) {
    const item = this.sent.get(frame.id);
    if (!item || item.socket !== socket) return false;
    if (frame.t === "head" && frame.status === 200 && item.body === undefined) item.body = "";
    else if (frame.t === "chunk" && item.body !== undefined && item.body.length + frame.data.length <= 128) item.body += frame.data;
    else {
      this.sent.delete(frame.id);
      const result = frame.t === "end" && !frame.isFailed && item.body ? parseNarrowResult(item.body) : null;
      if (result === "applied") await this.confirm(item.ref);
      else console.warn("Pending revoke not confirmed");
      if (result === "refused") this.report(item.ref, PhoneResult.Refused);
    }
    return true;
  }
}
