import type { Env } from "../env.ts";
import { buildConnectionReadyFrame, type GatewayReplyFrame } from "../gateway/gateway-frame.ts";
import { setObject } from "../sets/set-object.ts";
import { toTime } from "../shared/logic.ts";
import { StorageKey } from "../storage/storage-key.ts";
import { ConnectionListing, type PhoneListing } from "./connection-listing.ts";
import { armPhoneAlarm } from "./phone-alarm.ts";

const RETRY_CHECK_MS = 60_000;

export class ConnectionCheck {
  private readonly listing: ConnectionListing;

  constructor(private readonly storage: DurableObjectStorage, private readonly env: Env, private readonly nowMs: () => number) {
    this.listing = new ConnectionListing(nowMs);
  }

  async askWhenAgentsUse(socket: WebSocket | undefined): Promise<void> {
    this.storage.kv.delete(StorageKey.ConnectionCheckDue);
    await this.runOrRetryLater(async () => {
      if (socket && (await this.listAgentSets()).length > 0) this.listing.ask(socket);
    });
  }

  isDue(): boolean {
    const dueAtMs = toTime(this.storage.kv.get<unknown>(StorageKey.ConnectionCheckDue));
    return dueAtMs !== null && this.nowMs() >= dueAtMs;
  }

  async accept(socket: WebSocket, frame: GatewayReplyFrame): Promise<boolean> {
    if (!this.listing.isAnsweredBy(socket, frame)) return false;
    const listing = this.listing.accept(frame);
    if (listing !== null) await this.compareEachSet(socket, listing);
    return true;
  }

  private compareEachSet(socket: WebSocket, listing: PhoneListing): Promise<void> {
    return this.updateEachSet(async (set, account, phoneId) => {
      const readyRef = await set.compareWithPhone(account, phoneId, listing);
      if (readyRef !== null) socket.send(buildConnectionReadyFrame(readyRef));
    });
  }

  dropEnded(ref: string): Promise<void> {
    return this.updateEachSet((set, account, phoneId) => set.dropMemberEndedOnPhone(account, phoneId, ref));
  }

  private async runOrRetryLater(check: () => Promise<void>): Promise<void> {
    try {
      await check();
    } catch {
      console.warn("Phone connection check failed; it will be tried again");
      this.storage.kv.put(StorageKey.ConnectionCheckDue, this.nowMs() + RETRY_CHECK_MS);
      await armPhoneAlarm(this.storage);
    }
  }

  private async updateEachSet(update: (set: ReturnType<typeof setObject>, account: string, phoneId: string) => Promise<unknown>): Promise<void> {
    const account = this.storage.kv.get<string>(StorageKey.Owner);
    const phoneId = this.storage.kv.get<string>(StorageKey.Id);
    if (!account || !phoneId) return;
    await this.runOrRetryLater(async () => {
      for (const id of await this.listAgentSets()) await update(setObject(this.env, id), account, phoneId).catch(reportSkippedSet);
    });
  }

  private async listAgentSets(): Promise<string[]> {
    const account = this.storage.kv.get<string>(StorageKey.Owner);
    return account ? this.env.OWNER.get(this.env.OWNER.idFromName(account)).listAgentSets() : [];
  }
}

function reportSkippedSet(): void {
  console.warn("Agent connection skipped in a phone's connection check");
}
