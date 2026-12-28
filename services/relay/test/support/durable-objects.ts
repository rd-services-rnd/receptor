import { registerHooks } from "node:module";

const hooks = registerHooks({ resolve(specifier, context, next) {
  return specifier === "cloudflare:workers"
    ? { url: "data:text/javascript,export class DurableObject { constructor(ctx, env) { this.ctx=ctx; this.env=env; } }", shortCircuit: true }
    : next(specifier, context);
} });
export const { PhoneDO } = await import("../../src/phone/phone.ts");
export const { AgentSetDO } = await import("../../src/sets/agent-set.ts");
export const { OwnerDO } = await import("../../src/hosted/owner.ts");
export const { ApnsTokenDO } = await import("../../src/phone/shared-apns-token.ts");
export const { LinkCodesDO } = await import("../../src/owner/link-codes.ts");
hooks.deregister();
globalThis.WebSocketRequestResponsePair = class {};

function tagsOf(ws: unknown): string[] {
  return (ws as { tags?: string[] }).tags ?? ["phone"];
}

function withAttachment(ws: unknown): unknown {
  const socket = ws as { attachment?: unknown; serializeAttachment?: (value: unknown) => void; deserializeAttachment?: () => unknown };
  socket.serializeAttachment ??= (value) => { socket.attachment = structuredClone(value); };
  socket.deserializeAttachment ??= () => socket.attachment;
  return ws;
}

export function fixture(initial: Record<string, unknown>, sockets: unknown[] = [], name = "account") {
  sockets.forEach(withAttachment);
  const rows = new Map(Object.entries(initial));
  const trace: unknown[] = [];
  const alarms: number[] = [];
  const ctx = {
    id: { name },
    storage: {
      get: async (key: string) => { trace.push(["get", key]); return structuredClone(rows.get(key)); },
      put: async (key: string | Record<string, unknown>, value: unknown) => {
        trace.push(["put", key, value]);
        if (typeof key === "string") rows.set(key, structuredClone(value));
        else for (const [k, v] of Object.entries(key)) rows.set(k, structuredClone(v));
      },
      list: async ({ prefix }: { prefix: string }) => { trace.push(["list", prefix]); return new Map([...rows].filter(([k]) => k.startsWith(prefix)).map(([k, v]) => [k, structuredClone(v)])); },
      delete: async (keys: string[]) => { trace.push(["delete", keys]); for (const key of keys) rows.delete(key); },
      deleteAlarm: async () => { trace.push("deleteAlarm"); },
      deleteAll: async () => { trace.push("deleteAll"); rows.clear(); },
      kv: {
        get: (key: string) => { trace.push(["kv.get", key]); return structuredClone(rows.get(key)); },
        put: (key: string, value: unknown) => { trace.push(["kv.put", key, value]); rows.set(key, structuredClone(value)); },
        delete: (key: string) => { trace.push(["kv.delete", key]); return rows.delete(key); },
        list: ({ prefix }: { prefix: string }) => [...rows].filter(([k]) => k.startsWith(prefix)).map(([k, v]) => [k, structuredClone(v)]),
      },
      setAlarm: async (at: number) => { trace.push("setAlarm"); alarms.push(at); },
      getAlarm: async () => alarms.at(-1) ?? null,
    },
    waitUntil: (work: Promise<unknown>) => work,
    blockConcurrencyWhile: async (f: () => unknown) => f(),
    getWebSockets: (tag?: string) => tag === undefined ? sockets : sockets.filter((ws) => tagsOf(ws).includes(tag)),
    getTags: (ws: unknown) => tagsOf(ws),
    acceptWebSocket: (ws: { tags?: string[] }, tags: string[]) => { ws.tags = tags; sockets.push(withAttachment(ws)); },
    setWebSocketAutoResponse: () => {},
  };
  return { ctx, rows, trace, alarms };
}
