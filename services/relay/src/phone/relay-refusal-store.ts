import { StorageKey } from "../storage/storage-key.ts";
import { addRelayRefusal, clearRelayRefusalCounts, parseStoredRelayRefusals, type RelayRefusalKind, type RelayRefusals } from "./phone-status.ts";

export class RelayRefusalStore {
  constructor(private readonly storage: DurableObjectStorage) {}

  async getAll(): Promise<RelayRefusals> {
    return parseStoredRelayRefusals(await this.storage.get<unknown>(StorageKey.RelayRefusals));
  }

  async add(kind: RelayRefusalKind, nowMs: number): Promise<void> {
    await this.storage.put(StorageKey.RelayRefusals, addRelayRefusal(await this.getAll(), kind, nowMs));
  }

  async clearCounts(): Promise<void> {
    await this.storage.put(StorageKey.RelayRefusals, clearRelayRefusalCounts(await this.getAll()));
  }
}
