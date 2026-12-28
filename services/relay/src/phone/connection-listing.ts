import { REQUEST_ID_BYTES } from "../gateway/gateway-binary.ts";
import { buildRequestFrames, type GatewayReplyFrame } from "../gateway/gateway-frame.ts";
import { HEALTH_PATH } from "../gateway/gateway-path.ts";
import { CONNECTION_REF } from "../owner/connection-ref.ts";
import { JSON_TYPE } from "../shared/json-reply.ts";
import { isJsonObject, randomHex, toTime } from "../shared/logic.ts";
import type { PhoneFacts } from "../sets/set-record.ts";
import { parseClientName } from "../shared/client-name.ts";

const LISTING_MAX_CHARS = 512 * 1024;

export interface ListedConnection extends PhoneFacts {
  ref: string;
}

export interface PhoneListing {
  connections: ListedConnection[];
  askedAtMs: number;
}

interface Asked {
  socket: WebSocket;
  id: string;
  askedAtMs: number;
  text: string | null;
}

export class ConnectionListing {
  private asked: Asked | null = null;

  constructor(private readonly nowMs: () => number) {}

  ask(socket: WebSocket): void {
    const id = randomHex(REQUEST_ID_BYTES);
    this.asked = { socket, id, askedAtMs: this.nowMs(), text: null };
    for (const frame of buildRequestFrames(id, "GET", HEALTH_PATH, { accept: JSON_TYPE }, "")) socket.send(frame);
  }

  isAnsweredBy(socket: WebSocket, frame: GatewayReplyFrame): boolean {
    return this.asked?.socket === socket && this.asked.id === frame.id;
  }

  accept(frame: GatewayReplyFrame): PhoneListing | null {
    const { asked } = this;
    if (asked === null) return null;
    if (frame.t === "head" && frame.status === 200) {
      asked.text = "";
      return null;
    }
    if (frame.t === "chunk" && asked.text !== null && asked.text.length + frame.data.length <= LISTING_MAX_CHARS) {
      asked.text += frame.data;
      return null;
    }
    this.asked = null;
    if (frame.t !== "end" || frame.isFailed || asked.text === null) return reportUnreadable();
    const connections = parseListing(asked.text);
    return connections === null ? reportUnreadable() : { connections, askedAtMs: asked.askedAtMs };
  }
}

export function parseListing(text: string): ListedConnection[] | null {
  let value: unknown;
  try {
    value = JSON.parse(text);
  } catch {
    return null;
  }
  if (!isJsonObject(value) || !Array.isArray(value.connections)) return null;
  const connections: ListedConnection[] = [];
  for (const item of value.connections) {
    if (!isJsonObject(item) || typeof item.ref !== "string" || !CONNECTION_REF.test(item.ref)) return null;
    connections.push({
      ref: item.ref,
      client: typeof item.client === "string" ? parseClientName(item.client) : null,
      signedInAtMs: toTime(item.signedInMs) ?? toTime(item.createdMs),
      lastUsedAtMs: toTime(item.lastGoodCallMs),
    });
  }
  return connections;
}

function reportUnreadable(): null {
  console.warn("Phone connection list unreadable");
  return null;
}
