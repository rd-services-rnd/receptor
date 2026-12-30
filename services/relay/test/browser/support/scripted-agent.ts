import { createHash, randomBytes } from "node:crypto";
import type { ApprovalCheckReply } from "../../../src/approval/approval-contract.ts";
import { AGENT_CALLBACK, GATEWAY } from "./hosts.ts";
import type { RelayFetch } from "./relay-world.ts";

export interface AgentTokens { access_token: string; refresh_token: string }

export interface AgentSetup {
  clientId: string;
  redirect?: string;
}

const REFRESH_ADDRESS = /url=([^"]+)"/;
const WAITING_STEP = /data-step="([^"]+)"/;
const FINISH_STEP = /data-finish><input type="hidden" name="step" value="([^"]+)"/;
const RETURN_ADDRESS = /href="([^"]+)" data-return/;
const MAX_HOPS = 40;
type RelayReply = Awaited<ReturnType<RelayFetch>>;

class CookieJar {
  private readonly values = new Map<string, string>();

  constructor(cookie: string) {
    this.save(cookie.split("; "));
  }

  save(cookies: string[]): void {
    for (const cookie of cookies) {
      const pair = cookie.split(";")[0];
      this.values.set(pair.slice(0, pair.indexOf("=")), pair.slice(pair.indexOf("=") + 1));
    }
  }

  toString(): string {
    return [...this.values].map(([name, value]) => `${name}=${value}`).join("; ");
  }
}

export class ScriptedAgent {
  private readonly verifier = randomBytes(48).toString("base64url");
  readonly redirect: string;

  constructor(private readonly fetchRelay: RelayFetch, private readonly setup: AgentSetup) {
    this.redirect = setup.redirect ?? AGENT_CALLBACK;
  }

  buildAuthorizePath(chosenPhones: string[] = []): string {
    const query = new URLSearchParams({
      response_type: "code", client_id: this.setup.clientId, redirect_uri: this.redirect, state: "agent-state",
      code_challenge: createHash("sha256").update(this.verifier).digest("base64url"), code_challenge_method: "S256",
    });
    if (chosenPhones.length > 0) query.set("device_set", `choose.${chosenPhones.join(".")}`);
    return `/authorize?${query}`;
  }

  async authorise(cookie: string, phones: string[]): Promise<string> {
    const jar = new CookieJar(cookie);
    let path = this.buildAuthorizePath(phones);
    for (let hop = 0; hop < MAX_HOPS; hop++) {
      const next = await this.takeStep(jar, path, phones);
      const url = new URL(next, GATEWAY);
      if (url.origin !== GATEWAY) return url.searchParams.get("code") ?? "";
      path = url.pathname + url.search;
    }
    throw new Error("Sign-in never finished");
  }

  private async takeStep(jar: CookieJar, path: string, phones: string[]): Promise<string> {
    const res = await this.send(jar, path);
    const page = await res.text();
    const refresh = res.headers.get("location") ?? REFRESH_ADDRESS.exec(page)?.[1].replaceAll("&amp;", "&");
    if (refresh !== undefined) return refresh;
    const finished = FINISH_STEP.exec(page)?.[1];
    if (finished !== undefined) {
      const back = await (await this.send(jar, "/authorize/wait", new URLSearchParams({ step: finished, action: "finish" }))).text();
      return RETURN_ADDRESS.exec(back)?.[1].replaceAll("&amp;", "&") ?? "";
    }
    if (page.includes("data-choice")) return this.follow(await this.send(jar, path, new URLSearchParams(phones.map((id) => ["phone", id]))));
    const step = WAITING_STEP.exec(page)?.[1];
    if (step === undefined) throw new Error(`Sign-in stopped with ${res.status}`);
    const checked = await (await this.send(jar, "/api/approval/check", { step })).json() as ApprovalCheckReply;
    return checked.kind === "waiting" ? path : checked.location;
  }

  private follow(res: RelayReply): string {
    const location = res.headers.get("location");
    if (location === null) throw new Error(`Sign-in stopped with ${res.status}`);
    return location;
  }

  private async send(jar: CookieJar, path: string, body?: URLSearchParams | object): Promise<RelayReply> {
    const isForm = body instanceof URLSearchParams;
    const res = await this.fetchRelay(GATEWAY + path, {
      method: body === undefined ? "GET" : "POST", body: body === undefined ? undefined : isForm ? body.toString() : JSON.stringify(body),
      headers: { Cookie: jar.toString(), Origin: GATEWAY, ...(body !== undefined && { "Content-Type": isForm ? "application/x-www-form-urlencoded" : "application/json" }) },
    });
    jar.save(res.headers.getSetCookie());
    return res;
  }

  async startAuthorising(cookie: string, phones: string[]): Promise<void> {
    await this.send(new CookieJar(cookie), this.buildAuthorizePath(), new URLSearchParams(phones.map((id) => ["phone", id])));
  }

  async redeem(code: string): Promise<AgentTokens> {
    const res = await this.postToken({ grant_type: "authorization_code", redirect_uri: this.redirect, code_verifier: this.verifier, code });
    if (res.status !== 200) throw new Error(`The relay refused the code with ${res.status}: ${await res.text()}`);
    return await res.json() as AgentTokens;
  }

  async signIn(cookie: string, phones: string[]): Promise<AgentTokens> {
    return this.redeem(await this.authorise(cookie, phones));
  }

  refresh(tokens: AgentTokens) {
    return this.postToken({ grant_type: "refresh_token", refresh_token: tokens.refresh_token });
  }

  call(tokens: AgentTokens, device: string, cmd = "pwd", method: "tools/call" | "initialize" = "tools/call") {
    return this.fetchRelay(`${GATEWAY}/mcp`, {
      method: "POST",
      headers: { Authorization: `Bearer ${tokens.access_token}`, "Content-Type": "application/json", Accept: "application/json, text/event-stream" },
      body: JSON.stringify({ jsonrpc: "2.0", id: 1, method, params: { name: "exec", arguments: { device, cmd } } }),
    });
  }

  async addPhone(cookie: string, agentId: string, phoneId: string): Promise<void> {
    const jar = new CookieJar(cookie);
    const chooser = this.follow(await this.send(jar, "/api/agents/add-phone", new URLSearchParams({ agent: agentId })));
    const step = new URL(chooser, GATEWAY).searchParams.get("device_set") ?? "";
    let path = this.follow(await this.send(jar, "/authorize/wait", new URLSearchParams({ step, action: "choose", phone: phoneId })));
    for (let hop = 0; hop < MAX_HOPS && !path.startsWith("/agents/"); hop++) path = await this.takeStep(jar, path, []);
    if (!path.startsWith("/agents/")) throw new Error("Adding the phone never finished");
  }

  listDevicesReply(tokens: AgentTokens) {
    return this.call(tokens, "", "", "initialize");
  }

  async listDevices(tokens: AgentTokens): Promise<string[]> {
    const reply = await (await this.listDevicesReply(tokens)).json() as { result: { instructions: string } };
    return reply.result.instructions.replace(/^.*Devices: ([^.]*).*$/, "$1").split(", ").filter((device) => device !== "");
  }

  private postToken(form: Record<string, string>) {
    return this.fetchRelay(`${GATEWAY}/token`, {
      method: "POST", headers: { "Content-Type": "application/x-www-form-urlencoded" }, body: new URLSearchParams({ client_id: this.setup.clientId, ...form }).toString(),
    });
  }
}
