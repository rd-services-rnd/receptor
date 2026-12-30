import type { TestContext } from "node:test";
import { ApiPath } from "../../src/api/owner-api.ts";
import { worker } from "./gateway-world.ts";
import { GATEWAY_ORIGIN } from "./owner-jwt.ts";
import { listPhoneAgents, PHONE_SECRET, phoneAgentsWorld, type World } from "./phone-agents-world.ts";
import { ids } from "./set-world.ts";

export const [OLD, OTHER, NEW] = ids;

export function moveClock(t: TestContext) {
  const start = Date.now();
  let elapsedMs = 0;
  t.mock.method(Date, "now", () => start + elapsedMs);
  return (byMs: number) => { elapsedMs += byMs; };
}

export function letEveryPhoneJoin({ env, state }: World): void {
  const { PHONE } = env;
  env.PHONE = {
    ...PHONE,
    get: (id: string) => Object.assign(PHONE.get(id), {
      supportsDeviceSets: () => !state.offline.has(id), releaseOwnerToReplacement: () => true, linkOwner: () => ({ kind: "linked", previous: null }),
    }),
  };
}

export interface Started {
  ticket: string;
  authorizeQuery: string;
  expiresAtMs: number;
}

export function buildPhoneLocation({ authorizeQuery }: Started, changes: Record<string, string> = {}): string {
  const asked = new URLSearchParams(authorizeQuery);
  return asked.get("redirect_uri") + "?" + new URLSearchParams({ code: "private-code", state: asked.get("state")!, iss: GATEWAY_ORIGIN, ...changes });
}

export async function additionWorld(phones = ids, approved = 2) {
  const world = await phoneAgentsWorld(phones, approved);
  letEveryPhoneJoin(world);
  const [agentId] = world.stores.keys();
  const post = async (path: string, body: object, phoneId: string, secret = PHONE_SECRET) => {
    const response = await worker.fetch(new Request("https://api.example.test/v1/phone/agents/" + path, {
      method: "POST", headers: { Authorization: `Bearer ${phoneId}.${secret}` }, body: JSON.stringify(body),
    }), world.env);
    const text = await response.text();
    return { status: response.status, headers: response.headers, reply: text.startsWith("{") ? JSON.parse(text) : text };
  };
  const requestStart = (replaces?: string, { phone = NEW, agent = agentId } = {}) => post(agent + "/addition", { ...(replaces !== undefined && { replaces }) }, phone);
  const start = async (replaces?: string): Promise<Started> => (await requestStart(replaces)).reply;
  const finish = async (started: Started, { phone = NEW, agent = agentId, ticket = started.ticket, location = buildPhoneLocation(started) } = {}) =>
    (await post(agent + "/addition/finish", { ticket, location }, phone)).reply;
  const listPhones = async (agent = agentId): Promise<string[]> => {
    const { agents } = await (await listPhoneAgents(world, NEW)).json();
    return agents.find(({ id }: { id: string }) => id === agent)?.phones.map(({ device }: { device: string }) => device) ?? [];
  };
  const connectAnotherApp = async (): Promise<string> => {
    const query = new URLSearchParams(world.start.slice(world.start.indexOf("?")));
    query.set("client_id", "https://another.example/client.json");
    query.set("redirect_uri", "https://client.example/callback");
    const response = await world.get("/authorize?" + query, new URLSearchParams([["phone", OLD], ["phone", OTHER]]));
    let step = response.headers.get("location")!;
    while (step.startsWith("/")) step = await world.moveOn(step);
    await world.exchange(world.readCode(step), { client_id: "https://another.example/client.json" });
    world.frames.length = 0;
    world.endings.length = 0;
    return [...world.stores.keys()].at(-1)!;
  };
  const connectAnotherComputer = async (phones: string[]): Promise<{ Authorization: string }> => {
    const { access_token } = await (await world.exchange(await world.approveAll(phones))).json();
    world.frames.length = 0;
    world.endings.length = 0;
    return { Authorization: "Bearer " + access_token };
  };
  const signPhoneOut = async (device: string): Promise<void> => {
    Object.assign(world.state, { status: 401, tokenStatus: 401 });
    await world.exec(device);
    Object.assign(world.state, { status: 200, tokenStatus: 200 });
  };
  const addOnDashboard = async (phoneId: string): Promise<void> => {
    const page = await world.get(ApiPath.AddAgentPhone, new URLSearchParams({ agent: agentId }));
    const picked = await world.press(page.headers.get("location")!, "choose", [phoneId]);
    await world.check(picked.headers.get("location")!);
  };
  const interruptPhone = (interrupt: () => unknown): void => {
    const phone = world.env.PHONE.get(NEW);
    const { fetch } = phone;
    phone.fetch = async (url: string) => {
      phone.fetch = fetch;
      await interrupt();
      return fetch(url);
    };
  };
  return { ...world, connectAnotherComputer, signPhoneOut, addOnDashboard, interruptPhone, connectAnotherApp, agentId, set: world.env.AGENT_SET.get(agentId), post, requestStart, start, finish, listPhones };
}

export type AdditionWorld = Awaited<ReturnType<typeof additionWorld>>;
