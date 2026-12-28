import type { GatewayPurpose } from "../gateway/gateway-frame.ts";
import { StorageKey } from "../storage/storage-key.ts";
import { recordCallTotal } from "./call-totals.ts";
import {
  addConnectionRecord, buildSocketRecord, type CallEnd, type ConnectionRecord, type EndedCall, isListedCall, listUnexpiredRecords, parseStoredConnectionRecords, type PhoneSocketEnd, toCallRecord,
} from "./connection-records.ts";
import { armPhoneAlarm } from "./phone-alarm.ts";
import { parseStoredPhoneSeen } from "./phone-status.ts";
import { NO_WAKE_PUSHES } from "./wake-push-record.ts";

export class ConnectionLog {
  constructor(
    private readonly storage: DurableObjectStorage,
    private readonly nowMs: () => number,
    private readonly totals: AnalyticsEngineDataset | undefined,
  ) {}

  recordCall(call: EndedCall): void {
    const nowMs = this.nowMs();
    recordCallTotal(this.totals, call, parseStoredPhoneSeen(this.storage.kv.get<unknown>(StorageKey.Seen)), nowMs, Math.random);
    if (isListedCall(call)) this.add(toCallRecord(call, nowMs));
  }

  recordUnsentCall(id: string, purpose: GatewayPurpose, end: CallEnd.Offline | CallEnd.OverLimit): void {
    this.recordCall({
      id, purpose, end, startedAtMs: this.nowMs(), isSent: false, isWoken: false, firstFrameAtMs: null, lastFrameAtMs: null, socketOpenedAtMs: null, wakePushes: NO_WAKE_PUSHES,
    });
  }

  recordSocketEnd(openedAtMs: number | null, end: PhoneSocketEnd, closeCode: number | null): void {
    this.add(buildSocketRecord(openedAtMs, end, closeCode, this.nowMs()));
  }

  listNewestFirst(): ConnectionRecord[] {
    return listUnexpiredRecords(this.readAll(), this.nowMs()).reverse();
  }

  clear(): void {
    this.storage.kv.delete(StorageKey.ConnectionRecords);
  }

  removeExpired(): void {
    const records = this.readAll();
    const kept = listUnexpiredRecords(records, this.nowMs());
    if (kept.length === records.length) return;
    if (kept.length === 0) this.clear();
    else this.storage.kv.put(StorageKey.ConnectionRecords, kept);
  }

  private readAll(): ConnectionRecord[] {
    return parseStoredConnectionRecords(this.storage.kv.get<unknown>(StorageKey.ConnectionRecords));
  }

  private add(record: ConnectionRecord): void {
    if (this.storage.kv.get<unknown>(StorageKey.Owner) === undefined) return;
    const records = this.readAll();
    this.storage.kv.put(StorageKey.ConnectionRecords, addConnectionRecord(records, record));
    if (records.length === 0) armPhoneAlarm(this.storage).catch(() => { console.warn("Connection record alarm failed"); });
  }
}
