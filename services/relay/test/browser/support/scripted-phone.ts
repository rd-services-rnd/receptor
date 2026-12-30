import { randomBytes } from "node:crypto";
import type { Miniflare } from "miniflare";
import { GATEWAY } from "./hosts.ts";
import { readTestClockMs } from "./clock.ts";
import type { PhoneTokenReply, PhoneTokenStore } from "./phone-token-store.ts";

export interface PhoneConnection {
  ref: string;
  name: string;
  client: string;
  mode: string;
  isPaused: boolean;
  createdMs: number;
  signedInMs: number;
  lastGoodCallMs: number | null;
  lastRefusal: { atMs: number; reason: string } | null;
  signIn: { state: string; reason: string | null; refreshExpiresMs: number | null; lastRefreshMs: number | null };
  callsToday: number;
}

interface RequestFrame { id: string; method: string; path: string; headers: Record<string, string>; body: string }

export interface PhoneSetup {
  name: string;
  platform?: "android" | "ios";
  connections?: PhoneConnection[];
  tokens?: PhoneTokenStore;
}

const MONTH_MS = 30 * 86_400_000;
type PhoneSocket = NonNullable<Awaited<ReturnType<Miniflare["dispatchFetch"]>>["webSocket"]>;

export class ScriptedPhone {
  connections: PhoneConnection[];
  activity: object[] = [];
  requests: RequestFrame[] = [];
  ownerFrames: Record<string, unknown>[] = [];
  limitFrames: Record<string, unknown>[] = [];
  approval: "approve" | "decline" | "wait" = "approve";
  narrowing: "applied" | "refused" | "silent" = "applied";
  isSilent = false;
  answersInJson = false;
  matchNumber = "42";
  healthStatus = 200;
  nextConnection: Partial<PhoneConnection> = {};
  routePrefix = "";
  uploadPage: string | null = null;
  listing: unknown = null;
  private socket: PhoneSocket | null = null;
  private readonly waiting = new Map<string, { url: URL; keptRef: string | null; isApproved: boolean }>();
  private readonly usedOwnCodes = new Set<string>();
  private readonly keptRefs = new Map<string, string>();
  private readonly changedRefs = new Map<string, string>();
  private sequence = 0;

  constructor(private readonly worker: Miniflare, private readonly control: string, readonly id: string, readonly secret: string, readonly setup: PhoneSetup) {
    this.connections = setup.connections ?? [];
  }

  get name(): string {
    return this.setup.name;
  }

  async goOnline(): Promise<void> {
    const res = await this.worker.dispatchFetch(`${this.control}/v1/phone`, {
      headers: {
        Upgrade: "websocket", Authorization: this.authorization,
        "receptor-device-name": this.name, "receptor-app-version": "0.3.2361", "receptor-platform": this.setup.platform ?? "android",
        "x-receptor-device-sets": "1", "x-receptor-approval": "1",
      },
    });
    if (!res.webSocket) throw new Error(`The relay refused the phone with ${res.status}`);
    const socket = res.webSocket;
    socket.accept();
    socket.addEventListener("message", ({ data }) => this.receive(socket, data));
    this.socket = socket;
  }

  async goOffline(): Promise<void> {
    this.socket?.close(1000);
    this.socket = null;
    await new Promise((resolve) => setTimeout(resolve, 150));
  }

  get authorization(): string {
    return `Bearer ${this.id}.${this.secret}`;
  }

  listNarrowKinds(): string[] {
    return this.requests.filter(({ path }) => path === "/narrow").map(({ body }) => (JSON.parse(body) as { kind: string }).kind);
  }

  async startAddition(agentId: string, replaces?: string): Promise<{ ticket: string; location: string }> {
    const { ticket, authorizeQuery } = await this.postAddition(agentId, "", replaces === undefined ? {} : { replaces }) as { ticket: string; authorizeQuery: string };
    const asked = new URLSearchParams(authorizeQuery);
    const answer = new URLSearchParams({ code: `own-${this.sequence++}`, state: asked.get("state")!, iss: new URL(asked.get("resource")!).origin });
    return { ticket, location: `${asked.get("redirect_uri")}?${answer}` };
  }

  finishAddition(agentId: string, answer: { ticket: string; location: string }): Promise<unknown> {
    return this.postAddition(agentId, "/finish", answer);
  }

  private async postAddition(agentId: string, step: string, body: object): Promise<unknown> {
    const res = await this.worker.dispatchFetch(`${this.control}/v1/phone/agents/${agentId}/addition${step}`, { method: "POST", headers: { Authorization: this.authorization }, body: JSON.stringify(body) });
    const text = await res.text();
    return text.startsWith("{") ? JSON.parse(text) : res.status;
  }

  private receive(socket: PhoneSocket, data: unknown): void {
    if (typeof data !== "string" || !data.startsWith("{")) return;
    const frame = JSON.parse(data) as RequestFrame & { t: string };
    if (frame.t === "owner") this.ownerFrames.push({ ...frame });
    if (frame.t === "route") this.routePrefix = (JSON.parse(data) as { prefix: string }).prefix;
    if (frame.t === "limit") this.limitFrames.push({ ...frame });
    if (frame.t !== "req") return;
    this.requests.push(frame);
    if (this.isSilent || this.socket !== socket) return;
    const reply = this.buildReply(frame);
    if (reply === null) return;
    const { status = 200, headers = {}, body = "" } = reply;
    socket.send(JSON.stringify({ t: "head", id: frame.id, status, headers }));
    if (body) socket.send(JSON.stringify({ t: "chunk", id: frame.id, data: body }));
    socket.send(JSON.stringify({ t: "end", id: frame.id }));
  }

  private buildReply(frame: RequestFrame): { status?: number; headers?: Record<string, string>; body?: string } | null {
    const url = new URL(frame.path, GATEWAY);
    const json = (value: unknown) => ({ headers: { "content-type": "application/json" }, body: JSON.stringify(value) });
    if (url.pathname.startsWith("/u/") && this.uploadPage !== null) return { headers: { "content-type": "text/html" }, body: this.uploadPage };
    switch (url.pathname) {
      case "/health": return this.healthStatus === 200 ? json(this.listing ?? { connections: this.connections }) : { status: this.healthStatus };
      case "/activity": return json(this.buildActivityPage(url));
      case "/narrow": return this.narrowing === "silent" ? null : json({ result: this.applyNarrowing(JSON.parse(frame.body)) });
      case "/authorize": return this.startApproval(url, frame.headers["x-receptor-approval"]);
      case "/authorize/wait": return this.answerApproval(url.searchParams.get("id") ?? "");
      case "/token": return this.answerTokenRequest(new URLSearchParams(frame.body));
      case "/mcp": return this.setup.tokens?.isRefused(frame.headers.authorization) ? { status: 401 } : json({ jsonrpc: "2.0", id: (JSON.parse(frame.body) as { id: unknown }).id, result: { content: [{ type: "text", text: `Hello from ${this.name}` }] } });
      default: return { status: 404 };
    }
  }

  private buildActivityPage(url: URL) {
    const limit = Number(url.searchParams.get("limit") ?? 50);
    const before = Number(url.searchParams.get("before") ?? Number.MAX_SAFE_INTEGER);
    const older = (this.activity as { seq: number }[]).filter(({ seq }) => seq < before);
    return { entries: older.slice(0, limit), more: older.length > limit };
  }

  private applyNarrowing({ kind, ref }: { kind: string; ref: string | null }): string {
    if (this.narrowing === "refused") return "refused";
    if (kind === "revoke" || kind === "sign_out") this.connections = this.connections.filter((connection) => connection.ref !== ref);
    if (kind === "disconnect_all") this.connections = [];
    if (kind === "pause_agent") for (const connection of this.connections) if (connection.ref === ref) connection.isPaused = true;
    return "applied";
  }

  private startApproval(url: URL, approval: string | undefined) {
    const id = `wait${this.sequence++}`;
    this.waiting.set(id, { url, keptRef: approval === undefined ? null : findKeptRef(approval), isApproved: false });
    return this.buildWaitingPage(id);
  }

  private buildWaitingPage(id: string) {
    if (this.answersInJson) return buildJsonAnswer({ status: "waiting", id, matchNumber: this.matchNumber });
    return {
      headers: { "content-type": "text/html" },
      body: `<!doctype html><html lang="en-GB"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">`
        + `<meta http-equiv="refresh" content="1;url=/authorize/wait?id=${id}"><title>Receptor</title></head><body><main><h1>Approve on your phone</h1><p><b>Claude</b> wants to connect.</p><p>Choose this number on your phone.</p><p class="match">${this.matchNumber}</p></main></body></html>`,
    };
  }

  approveWaiting(): void {
    this.approval = "approve";
    for (const id of this.waiting.keys()) this.approve(id);
  }

  private approve(id: string): void {
    const request = this.waiting.get(id)!;
    if (request.isApproved) return;
    request.isApproved = true;
    if (request.keptRef === null) return;
    this.keptRefs.set(`code-${id}`, request.keptRef);
    this.setup.tokens?.endAtApproval(request.keptRef);
  }

  private answerApproval(id: string) {
    if (this.approval === "wait") return this.buildWaitingPage(id);
    const { url: request } = this.waiting.get(id)!;
    if (this.approval === "approve") this.approve(id);
    const back = new URL(request.searchParams.get("redirect_uri")!);
    if (this.approval === "decline") back.searchParams.set("error", "access_denied");
    else back.searchParams.set("code", `code-${id}`);
    back.searchParams.set("state", request.searchParams.get("state")!);
    back.searchParams.set("iss", GATEWAY);
    return this.answersInJson ? buildJsonAnswer({ status: "answered", location: back.href }) : { status: 302, headers: { location: back.href } };
  }

  changeRef(connection: PhoneConnection, ref: string): void {
    this.changedRefs.set(connection.ref, ref);
    connection.ref = ref;
  }

  private answerTokenRequest(form: URLSearchParams) {
    const { tokens } = this.setup;
    const code = form.get("code") ?? "";
    const isUsed = this.usedOwnCodes.has(code);
    if (code.startsWith("own-")) this.usedOwnCodes.add(code);
    const replay = isUsed ? "refused" : tokens?.findReply(form);
    if (replay === "refused") return { status: 400, headers: { "content-type": "application/json" }, body: JSON.stringify({ error: "invalid_grant" }) };
    const reply = replay ?? this.createConnection(form);
    if (replay === undefined) tokens?.save(form, reply, this.keptRefs.get(code));
    return { headers: { "content-type": "application/json" }, body: JSON.stringify(reply) };
  }

  private createConnection(form: URLSearchParams): PhoneTokenReply {
    const isSignIn = form.get("grant_type") === "authorization_code";
    const ref = isSignIn ? this.nextConnection.ref ?? randomBytes(16).toString("hex") : this.findRenewedRef(form.get("refresh_token") ?? "");
    const now = readTestClockMs();
    if (isSignIn) {
      const kept = this.keptRefs.get(form.get("code") ?? "");
      this.connections = this.connections.filter((connection) => connection.ref !== kept);
      this.connections.push({
        ref, name: "Claude", client: new URL(form.get("client_id")!).host, mode: "trusted", isPaused: false, createdMs: now, signedInMs: now, lastGoodCallMs: null, lastRefusal: null,
        signIn: { state: "valid", reason: null, refreshExpiresMs: now + MONTH_MS, lastRefreshMs: null }, callsToday: 0, ...this.nextConnection,
      });
    }
    const serial = this.sequence++;
    return { connection_ref: ref, access_token: `access-${ref}-${serial}`, refresh_token: `refresh-${ref}-${serial}`, expires_in: 900 };
  }

  private findRenewedRef(refreshToken: string): string {
    const issuedRef = refreshToken.split("-")[1];
    return this.changedRefs.get(issuedRef) ?? issuedRef;
  }
}

function buildJsonAnswer(answer: object) {
  return { headers: { "content-type": "application/json" }, body: JSON.stringify(answer) };
}

function findKeptRef(approval: string): string | null {
  const { connectionRef } = JSON.parse(approval) as { connectionRef?: string };
  return connectionRef ?? null;
}
