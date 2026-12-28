import { APPROVAL_SOCKET } from "../approval/approval-reason.ts";
import { GatewayPurpose, type GatewayFrame } from "../gateway/gateway-frame.ts";
import { SET_SOCKET } from "../sets/set-phone.ts";
import { isJsonObject } from "../shared/logic.ts";
import { PhoneSocketEnd } from "./connection-records.ts";

export enum SocketClose {
  Replaced = 4000,
  Deleted = 4002,
}

interface PhoneSocketState {
  openedAtMs: number | null;
  isEndReported: boolean;
}

type SocketEndReport = (openedAtMs: number | null, end: PhoneSocketEnd, closeCode: number | null) => void;

export class PhoneSockets {
  constructor(
    private readonly ctx: DurableObjectState,
    private readonly onClosing: (ws: WebSocket) => void,
    private readonly onEnded: SocketEndReport,
  ) {}

  markOpened(ws: WebSocket, nowMs: number): void {
    ws.serializeAttachment({ openedAtMs: nowMs, isEndReported: false } satisfies PhoneSocketState);
  }

  findOpenedAtMs(): number | null {
    const newest = this.listOpen().at(-1);
    return newest === undefined ? null : parseSocketState(newest.deserializeAttachment()).openedAtMs;
  }

  listAll(): WebSocket[] {
    return this.ctx.getWebSockets("phone");
  }

  listOpen(): WebSocket[] {
    return this.listAll().filter((ws) => ws.readyState !== WebSocket.CLOSING && ws.readyState !== WebSocket.CLOSED);
  }

  listOpenWithSets(): WebSocket[] {
    return this.listAll().filter((ws) => this.ctx.getTags(ws).includes(SET_SOCKET) && ws.readyState === WebSocket.OPEN);
  }

  supportsNamedApprovals(): boolean {
    const sockets = this.listOpenWithSets();
    return sockets.length > 0 && sockets.every(ws => this.ctx.getTags(ws).includes(APPROVAL_SOCKET));
  }

  sendGateway(frame: string | ArrayBuffer, purpose?: GatewayPurpose, approval = false): boolean {
    if (purpose !== GatewayPurpose.DeviceSet) return this.send(frame);
    if (approval && !this.supportsNamedApprovals()) return false;
    return this.send(frame, this.listOpenWithSets());
  }

  hasOpen(): boolean {
    return this.listOpen().length > 0;
  }

  send(frame: GatewayFrame | ArrayBuffer, sockets: WebSocket[] = this.listAll()): boolean {
    let sent = false;
    for (const ws of sockets) {
      try { ws.send(frame); sent = true; } catch { console.warn("Phone socket send failed"); }
    }
    return sent;
  }

  reportEnd(ws: WebSocket, end: PhoneSocketEnd, closeCode: number | null): void {
    const state = parseSocketState(ws.deserializeAttachment());
    if (state.isEndReported) return;
    ws.serializeAttachment({ ...state, isEndReported: true } satisfies PhoneSocketState);
    this.onEnded(state.openedAtMs, end, closeCode);
  }

  closeAll(code: SocketClose, reason: "deleted" | PhoneSocketEnd.Replaced | PhoneSocketEnd.Silent): void {
    for (const ws of this.listAll()) {
      this.onClosing(ws);
      if (reason !== "deleted") this.reportEnd(ws, reason, code);
      try { ws.close(code, reason); } catch { console.warn("Phone socket close failed"); }
    }
  }
}

function parseSocketState(value: unknown): PhoneSocketState {
  const { openedAtMs, isEndReported } = isJsonObject(value) ? value : {};
  return { openedAtMs: typeof openedAtMs === "number" ? openedAtMs : null, isEndReported: isEndReported === true };
}
