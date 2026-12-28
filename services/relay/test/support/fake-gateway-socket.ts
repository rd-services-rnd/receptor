import type { GatewaySocket } from "../../src/gateway/gateway-forward.ts";
import type { GatewayFrame } from "../../src/gateway/gateway-frame.ts";
import { toWireData } from "./wire-data.ts";

export class FakeGatewaySocket implements GatewaySocket {
  binaryType: "arraybuffer" | "blob" = "blob";
  sent: GatewayFrame[] = [];
  closed: [number | undefined, string | undefined][] = [];
  private listeners: Record<string, ((event: { data: unknown }) => void)[]> = {};
  accept() {}
  send(frame: GatewayFrame) { this.sent.push(frame); }
  close(code?: number, reason?: string) { this.closed.push([code, reason]); }
  addEventListener(type: string, listener: (event: { data: unknown }) => void) { (this.listeners[type] ??= []).push(listener); }
  emit(type: string, data?: unknown) { for (const l of this.listeners[type] ?? []) l({ data }); }
  emitClose(code: number) { for (const l of this.listeners.close ?? []) (l as (event: { code: number }) => void)({ code }); }
  deliver(data: unknown) { this.emit("message", data); }
  frame(value: unknown) { this.deliver(toWireData(value)); }
}
