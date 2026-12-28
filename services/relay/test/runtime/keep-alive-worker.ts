import { type GatewaySocket, relayReplyWithRefusal } from "../../src/gateway/gateway-forward.ts";

const REPLY = [
  { t: "head", id: "ab".repeat(16), status: 200, headers: { "content-type": "text/event-stream" } },
  { t: "chunk", id: "ab".repeat(16), data: "data: 1\n\n" },
];

class RepeatingSocket implements GatewaySocket {
  binaryType: "arraybuffer" | "blob" = "blob";
  private onMessage: ((event: { data: unknown }) => void) | null = null;
  accept(): void {}
  close(): void {}
  send(): void {
    for (const frame of REPLY) queueMicrotask(() => this.onMessage?.({ data: JSON.stringify(frame) }));
  }
  addEventListener(type: string, listener: (event: never) => void): void {
    if (type === "message") this.onMessage = listener as (event: { data: unknown }) => void;
  }
}

export default {
  fetch: () => relayReplyWithRefusal(new RepeatingSocket(), ["request"], { replyTimeoutMs: 30_000, keepAliveMs: 100 }).then(reply => reply.res),
};
