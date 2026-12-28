import { TEST_CONTROL_HOST } from "./hosts.ts";

export function buildWorkerEntry(main: string): string {
  return `
import worker, * as relay from ${JSON.stringify(main)};
const readRealClock = Date.now.bind(Date);
let skewMs = 0;
Date.now = () => readRealClock() + skewMs;
const stops = [];
const callerSockets = [];
const acceptSocket = WebSocket.prototype.accept;
WebSocket.prototype.accept = function (...options) {
  const socket = { code: null, wasClean: null };
  callerSockets.push(socket);
  this.addEventListener("close", ({ code, wasClean }) => Object.assign(socket, { code, wasClean }));
  return acceptSocket.apply(this, options);
};

function stopHere(object, method, when) {
  const at = stops.findIndex((stop) => stop.object === object && stop.method === method && stop.when === when);
  if (at < 0) return;
  stops.splice(at, 1);
  throw new Error("Stopped by the test");
}

function addTestDoors(name, Base) {
  class Tested extends Base {
    testHasName() { return this.ctx.id.name !== undefined; }
    testRead() { return Object.fromEntries(this.ctx.storage.kv.list()); }
    testWrite(key, value) { this.ctx.storage.kv.put(key, value); }
    testDelete(key) { this.ctx.storage.kv.delete(key); }
    testRestart() { this.ctx.abort("Restarted by the test"); }
    async testAlarm() { await this.alarm(); }
  }
  const seen = new Set(["constructor"]);
  for (let proto = Base.prototype; proto && proto.constructor.name !== "DurableObject" && proto !== Object.prototype; proto = Object.getPrototypeOf(proto)) {
    for (const [method, { value }] of Object.entries(Object.getOwnPropertyDescriptors(proto))) {
      if (seen.has(method) || typeof value !== "function") continue;
      seen.add(method);
      Tested.prototype[method] = function (...args) {
        stopHere(name, method, "before");
        const result = value.apply(this, args);
        if (!stops.some((stop) => stop.object === name && stop.method === method)) return result;
        if (typeof result?.then !== "function") { stopHere(name, method, "after"); return result; }
        return result.then((settled) => { stopHere(name, method, "after"); return settled; });
      };
    }
  }
  return Tested;
}

export const PhoneDO = addTestDoors("PHONE", relay.PhoneDO);
export const OwnerDO = addTestDoors("OWNER", relay.OwnerDO);
export const LinkCodesDO = addTestDoors("LINK_CODES", relay.LinkCodesDO);
export const AgentSetDO = addTestDoors("AGENT_SET", relay.AgentSetDO);
export const ApnsTokenDO = addTestDoors("APNS_TOKEN", relay.ApnsTokenDO);

async function serveTestControl(req, env) {
  const { kind, ...input } = await req.json();
  if (kind === "skip") skewMs += input.ms;
  if (kind === "stop") stops.push(input);
  if (kind === "list-caller-sockets") return Response.json(callerSockets);
  if (kind === "clear-stops") return Response.json(stops.splice(0).length);
  if (kind !== "call") return Response.json(null);
  const namespace = env[input.object];
  const id = namespace.idFromName(input.name);
  const result = await namespace.get(input.isNameless ? namespace.idFromString(id.toString()) : id)[input.method](...input.args);
  return Response.json(result ?? null);
}

export default {
  fetch(req, env, ctx) {
    return new URL(req.url).hostname === ${JSON.stringify(TEST_CONTROL_HOST)} ? serveTestControl(req, env) : worker.fetch(req, env, ctx);
  },
};
`;
}
