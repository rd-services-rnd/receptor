import { createHash, randomBytes } from "node:crypto";
import type { Miniflare } from "miniflare";
import { type Browser, chromium } from "playwright-core";
import { readTestClockSkewMs, skipTestClock } from "./clock.ts";
import { CLAUDE, CONTROL, GATEWAY, TEST_CONTROL } from "./hosts.ts";
import { type BrowserSetup, OwnerBrowser, type OwnerIdentity } from "./owner-browser.ts";
import { type RelaySetup, ROUTE_KEY, startRelay } from "./relay-process.ts";
import { type AgentSetup, ScriptedAgent } from "./scripted-agent.ts";
import { type PhoneSetup, ScriptedPhone } from "./scripted-phone.ts";
import { signClerkToken, signRelaySession } from "./sign-in-issuer.ts";

export async function signInAgent(world: RelayWorld, names = ["Pixel"]) {
  const owner = world.createOwner();
  const phones: ScriptedPhone[] = [];
  for (const name of names) phones.push(await owner.addPhone(name));
  const agent = owner.createAgent(CLAUDE);
  const tokens = await agent.signIn(owner.cookie, phones.map(({ id }) => id));
  return { owner, phones, agent, tokens };
}

export type RelayFetch = (url: string, init?: Parameters<Miniflare["dispatchFetch"]>[1]) => ReturnType<Miniflare["dispatchFetch"]>;
export type ObjectName = "PHONE" | "OWNER" | "LINK_CODES" | "AGENT_SET" | "APNS_TOKEN";
export interface PhoneIdentity {
  id: string;
  secret: string;
}

export interface CallerSocket {
  code: number | null;
  wasClean: boolean | null;
}

const NAMELESS_START_TURNS = 10;
const ENROL_GRANT = /enrolGrant=([^&"]+)/;

export class RelayWorld {
  private browser: Browser | null = null;
  private readonly phones: ScriptedPhone[] = [];

  private constructor(readonly worker: Miniflare, readonly port: number, readonly bindings: Record<string, string>) {}

  static async open(setup: RelaySetup = {}): Promise<RelayWorld> {
    const { worker, port, bindings } = await startRelay(setup);
    const world = new RelayWorld(worker, port, bindings);
    await world.joinTestClock();
    return world;
  }

  private async joinTestClock(): Promise<void> {
    const ms = readTestClockSkewMs();
    if (ms > 0) await this.runControl({ kind: "skip", ms });
  }

  private get control(): string {
    return this.bindings.PUBLIC_HOST === undefined ? CONTROL : GATEWAY;
  }

  readonly fetch: RelayFetch = (url, init) => this.worker.dispatchFetch(url, { redirect: "manual", ...init });

  createOwner(): TestOwner {
    const id = randomBytes(6).toString("hex");
    return new TestOwner(this, { subject: `user_${id}`, email: `owner-${id}@example.com` });
  }

  async openBrowser(owner: OwnerIdentity, setup: BrowserSetup = {}): Promise<OwnerBrowser> {
    this.browser ??= await chromium.launch({
      args: ["--no-proxy-server", `--host-resolver-rules=MAP *.localhost:443 127.0.0.1:${this.port}, MAP * ~NOTFOUND, EXCLUDE 127.0.0.1`],
    });
    return OwnerBrowser.open(this.browser, owner, setup);
  }

  async enrolPhone(cookie: string, setup: PhoneSetup, form?: Record<string, string>): Promise<ScriptedPhone> {
    return this.connectPhone(await this.enrol(cookie, form), setup);
  }

  async enrol(cookie: string, form: Record<string, string> = { link: "new" }): Promise<PhoneIdentity> {
    const verifier = randomBytes(40).toString("base64url");
    const challenge = createHash("sha256").update(verifier).digest("base64url");
    const page = await (await this.fetch(`${GATEWAY}/enrol?challenge=${challenge}`, {
      method: "POST", body: new URLSearchParams(form).toString(), headers: { Cookie: cookie, Origin: GATEWAY, "Content-Type": "application/x-www-form-urlencoded" },
    })).text();
    const grant = ENROL_GRANT.exec(page)?.[1];
    if (grant === undefined) throw new Error("The relay gave no enrolment grant");
    const res = await this.fetch(`${this.control}/v1/enrol`, {
      method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ kind: "gateway", grant: decodeURIComponent(grant), verifier }),
    });
    const { id, secret } = await res.json() as PhoneIdentity;
    return { id, secret };
  }

  async connectPhone({ id, secret }: PhoneIdentity, setup: PhoneSetup): Promise<ScriptedPhone> {
    const phone = new ScriptedPhone(this.worker, this.control, id, secret, setup);
    await phone.goOnline();
    this.phones.push(phone);
    return phone;
  }

  async skipTime(ms: number): Promise<void> {
    skipTestClock(ms);
    await this.runControl({ kind: "skip", ms });
  }

  async stopOnce(object: ObjectName, method: string, when: "before" | "after"): Promise<void> {
    await this.runControl({ kind: "stop", object, method, when });
  }

  async callObject<T>(object: ObjectName, name: string, method: string, ...args: unknown[]): Promise<T> {
    return await this.runControl({ kind: "call", object, name, method, args }) as T;
  }

  async restartObject(object: ObjectName, name: string): Promise<void> {
    await this.callObject(object, name, "testRestart").catch(() => undefined);
  }

  async startNameless(object: ObjectName, name: string, prepareStorage: () => Promise<unknown>): Promise<void> {
    for (let turn = 0; turn < NAMELESS_START_TURNS; turn++) {
      await prepareStorage();
      await this.restartObject(object, name);
      if (await this.runControl({ kind: "call", object, name, method: "testHasName", args: [], isNameless: true }) === false) return;
    }
    throw new Error("Other calls kept starting the object with its name");
  }

  async listCallerSockets(): Promise<CallerSocket[]> {
    return await this.runControl({ kind: "list-caller-sockets" }) as CallerSocket[];
  }

  async countUnusedStops(): Promise<number> {
    return await this.runControl({ kind: "clear-stops" }) as number;
  }

  async close(): Promise<void> {
    await this.browser?.close();
    await Promise.all(this.phones.map((phone) => phone.goOffline()));
    await this.worker.dispose();
  }

  private async runControl(input: object): Promise<unknown> {
    const res = await this.fetch(TEST_CONTROL, { method: "POST", body: JSON.stringify(input) });
    if (!res.ok) throw new Error(await res.text());
    return res.json();
  }
}

export class TestOwner {
  constructor(readonly world: RelayWorld, readonly identity: OwnerIdentity) {}

  get cookie(): string {
    return `__Host-receptor=${signRelaySession(this.identity.subject, this.identity.email, ROUTE_KEY)}`;
  }

  get clerkCookie(): string {
    return `__session=${signClerkToken(this.identity.subject, this.identity.email)}`;
  }

  openBrowser(setup?: BrowserSetup): Promise<OwnerBrowser> {
    return this.world.openBrowser(this.identity, setup);
  }

  addPhone(name: string, setup: Omit<PhoneSetup, "name"> = {}): Promise<ScriptedPhone> {
    return this.world.enrolPhone(this.cookie, { name, ...setup });
  }

  createAgent(clientId: string, redirect?: AgentSetup["redirect"]): ScriptedAgent {
    return new ScriptedAgent(this.world.fetch, { clientId, redirect });
  }

  get(path: string) {
    return this.world.fetch(GATEWAY + path, { headers: { Cookie: this.cookie } });
  }

  post(path: string, body: object | URLSearchParams, headers: Record<string, string> = {}) {
    const isForm = body instanceof URLSearchParams;
    return this.world.fetch(GATEWAY + path, {
      method: "POST", body: isForm ? body.toString() : JSON.stringify(body),
      headers: { Cookie: this.cookie, Origin: GATEWAY, "Content-Type": isForm ? "application/x-www-form-urlencoded" : "application/json", ...headers },
    });
  }
}
