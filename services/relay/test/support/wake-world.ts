import { forwardCall } from "./forward-call.ts";
import { hasPendingCrypto } from "./pending-crypto.ts";
import { fixture, OwnerDO, PhoneDO } from "./durable-objects.ts";
import { type ApnsPushRequest, type ApnsSender, type ApnsSendResult } from "../../src/phone/apns.ts";
import { ApnsEnvironment } from "../../src/phone/push-token.ts";
import { StorageKey } from "../../src/storage/storage-key.ts";
import { sha256Hex } from "../../src/shared/logic.ts";
import { GATEWAY_ORIGIN } from "./owner-jwt.ts";
import { namespace, phoneId as defaultId, phoneSecret, routeKey } from "./gateway-world.ts";

const realSetTimeout = globalThis.setTimeout;

export class FakeClock {
  nowMs = 1_700_000_000_000;
  private nextId = 1;
  private timers = new Map<number, { atMs: number; fn: () => void }>();

  setTimeout = (fn: () => void, ms = 0): number => {
    const id = this.nextId++;
    this.timers.set(id, { atMs: this.nowMs + ms, fn });
    return id;
  };

  clearTimeout = (id: unknown): void => {
    this.timers.delete(id as number);
  };

  get pendingCount(): number { return this.timers.size; }

  async settle(): Promise<void> {
    for (let quietTurns = 0; quietTurns < 6; quietTurns = hasPendingCrypto() ? 0 : quietTurns + 1) await new Promise<void>((r) => realSetTimeout(r, 0));
  }

  async waitForTimer(delayMs: number): Promise<void> {
    const deadline = Date.now() + 2_000;
    while (![...this.timers.values()].some(task => task.atMs === this.nowMs + delayMs)) {
      if (Date.now() >= deadline) throw new Error("Wake timer was never scheduled");
      await new Promise<void>(resolve => realSetTimeout(resolve, 0));
    }
  }

  async advanceBy(ms: number): Promise<void> {
    const target = this.nowMs + ms;
    while (true) {
      await this.settle();
      const next = [...this.timers.entries()]
        .filter(([, task]) => task.atMs <= target)
        .sort((a, b) => a[1].atMs - b[1].atMs || a[0] - b[0])[0];
      if (!next) break;
      const [id, task] = next;
      this.timers.delete(id);
      this.nowMs = task.atMs;
      task.fn();
    }
    this.nowMs = target;
    await this.settle();
  }
}

export class LinkedSocket {
  readyState = WebSocket.OPEN;
  binaryType: "arraybuffer" | "blob" = "blob";
  tags?: string[];
  closed: [number, string][] = [];
  private accepted = false;
  private queued: (() => void)[] = [];
  private listeners: Record<string, ((event: unknown) => void)[]> = {};
  peer!: LinkedSocket;
  onPeerMessage?: (data: string | ArrayBuffer) => void;
  onPeerClose?: (code: number, reason: string) => void;

  accept(): void {
    this.accepted = true;
    const items = this.queued.splice(0);
    for (const item of items) queueMicrotask(item);
  }

  addEventListener(type: string, listener: (event: unknown) => void): void {
    (this.listeners[type] ??= []).push(listener);
  }

  private deliver(type: string, event: unknown): void {
    const emit = () => { for (const listener of this.listeners[type] ?? []) listener(event); };
    if (this.accepted) queueMicrotask(emit);
    else this.queued.push(emit);
  }

  send(data: string | ArrayBuffer): void {
    if (this.peer.onPeerMessage) queueMicrotask(() => this.peer.onPeerMessage!(data));
    else this.peer.deliver("message", { data });
  }

  close(code = 1000, reason = ""): void {
    this.closed.push([code, reason]);
    if (this.peer.onPeerClose) queueMicrotask(() => this.peer.onPeerClose!(code, reason));
    else this.peer.deliver("close", { code, reason });
  }

}

const IOS_TOKEN = {
  platform: "ios" as const,
  apnsToken: "ab".repeat(32),
  apnsEnv: ApnsEnvironment.Sandbox,
  bundleId: "app.receptor.ios",
};

export async function setupWakeWorld(options: {
  hasIosToken?: boolean;
  phoneId?: string;
  sets?: Record<string, unknown>;
  apnsResult?: (req: ApnsPushRequest) => ApnsSendResult | Promise<ApnsSendResult>;
} = {}) {
  const phoneId = options.phoneId ?? defaultId;
  const clock = new FakeClock();
  const pushes: ApnsPushRequest[] = [];
  const apns: ApnsSender = {
    async send(req) {
      pushes.push(req);
      return options.apnsResult ? options.apnsResult(req) : { kind: "sent", uniqueId: null };
    },
  };
  const sockets: LinkedSocket[] = [];
  const phoneRows = fixture({
    id: phoneId,
    owner: "user_owner1",
    auth: { secretHash: await sha256Hex(phoneSecret), host: `${phoneId}.example.test`, created: 1 },
    ...(options.hasIosToken !== false ? { [StorageKey.PushToken]: IOS_TOKEN } : {}),
  }, sockets);
  const env: Record<string, unknown> = {
    ...options.sets,
    ZONE: "example.test",
    CONTROL_LABEL: "api",
    GATEWAY_HOST: "mcp.gateway.test",
    GATEWAY_ROUTE_KEY: routeKey,
  };
  env.OWNER = namespace(() => new OwnerDO(fixture({}).ctx, env as never));
  let phoneObj!: InstanceType<typeof PhoneDO>;
  phoneObj = new PhoneDO(phoneRows.ctx, env as never, () => clock.nowMs, apns);
  const rawFetch = phoneObj.fetch.bind(phoneObj);
  phoneObj.fetch = ((input: RequestInfo | URL, init?: RequestInit) => rawFetch(input instanceof Request ? input : new Request(input, init))) as typeof phoneObj.fetch;
  env.PHONE = namespace(() => phoneObj);

  const OriginalPair = globalThis.WebSocketPair;
  const OriginalResponse = globalThis.Response;
  const OriginalSetTimeout = globalThis.setTimeout;
  const OriginalClearTimeout = globalThis.clearTimeout;

  const g = globalThis as unknown as Record<string, unknown>;
  g.setTimeout = clock.setTimeout;
  g.clearTimeout = clock.clearTimeout;
  g.WebSocketPair = class {
    0: LinkedSocket;
    1: LinkedSocket;
    constructor() {
      this[0] = new LinkedSocket();
      this[1] = new LinkedSocket();
      this[0].peer = this[1];
      this[1].peer = this[0];
      this[1].onPeerMessage = (data) => { void phoneObj.webSocketMessage(this[1] as never, data); };
      this[1].onPeerClose = (code, reason) => { void phoneObj.webSocketClose(this[1] as never, code, reason); };
    }
  };
  g.Response = class extends OriginalResponse {
    webSocket?: unknown;
    private readonly customStatus?: number;
    constructor(body: BodyInit | null = null, init: { status: number; webSocket?: unknown; headers?: HeadersInit } = { status: 200 }) {
      super(init.status === 101 ? null : body, { status: init.status === 101 ? 200 : init.status, headers: init.headers });
      if (init.status === 101) this.customStatus = 101;
      this.webSocket = init.webSocket;
    }
    override get status(): number {
      return this.customStatus ?? super.status;
    }
  };

  async function mcpRequest(body = '{"method":"ping"}'): Promise<Response> {
    return forwardCall(env, phoneId, GATEWAY_ORIGIN, body);
  }

  async function connectPhone(replyBody = { ok: true }, headers: Record<string, string> = {}) {
    const res = await phoneObj.fetch(new Request("https://api.example.test/v1/phone", {
      headers: { Upgrade: "websocket", Authorization: `Bearer ${phoneId}.${phoneSecret}`, "Receptor-Platform": "ios", ...headers },
    })) as unknown as { webSocket: LinkedSocket };
    const phoneClient = res.webSocket;
    phoneClient.accept();
    const serverSocket = sockets.find((s) => s.tags?.includes("phone") && s.peer === phoneClient)!;
    const received: unknown[] = [];
    phoneClient.addEventListener("message", (raw) => {
      const frame = JSON.parse((raw as { data: string }).data) as { t: string; id?: string };
      received.push(frame);
      if (frame.t === "req" && frame.id) {
        const id = frame.id;
        void phoneObj.webSocketMessage(serverSocket as never, JSON.stringify({ t: "head", id, status: 200, headers: { "content-type": "application/json" } }));
        void phoneObj.webSocketMessage(serverSocket as never, JSON.stringify({ t: "chunk", id, data: JSON.stringify(replyBody) }));
        void phoneObj.webSocketMessage(serverSocket as never, JSON.stringify({ t: "end", id }));
      }
    });
    return { phoneClient, serverSocket, received };
  }

  function restore() {
    g.WebSocketPair = OriginalPair;
    g.Response = OriginalResponse;
    g.setTimeout = OriginalSetTimeout;
    g.clearTimeout = OriginalClearTimeout;
  }

  return { clock, pushes, phoneRows, phoneObj, env, sockets, mcpRequest, connectPhone, restore };
}
