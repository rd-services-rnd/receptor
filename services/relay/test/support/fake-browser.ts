import vm from "node:vm";

type Listener = (event?: unknown) => unknown;

export class FakeElement {
  hidden = false;
  disabled = false;
  value = "";
  submitCount = 0;
  textContent = "";
  private listeners: Record<string, Listener[]> = {};

  set innerHTML(_: string) { throw new Error("innerHTML was set"); }
  set outerHTML(_: string) { throw new Error("outerHTML was set"); }

  submit(): void {
    this.submitCount += 1;
  }

  addEventListener(type: string, listener: Listener): void {
    (this.listeners[type] ??= []).push(listener);
  }

  async click(): Promise<void> {
    await Promise.all((this.listeners.click ?? []).map((listener) => listener({ type: "click" })));
  }
}

export interface FakeClerk {
  user: { id: string } | null;
  signedOut: boolean;
  load(): Promise<void>;
  session: { getToken(): Promise<string> } | null;
  signOut(): Promise<void>;
}

export function buildFakeClerk(userId: string | null): FakeClerk {
  const clerk: FakeClerk = {
    user: userId === null ? null : { id: userId },
    signedOut: false,
    async load() {},
    session: userId === null ? null : { getToken: async () => "token" },
    async signOut() { clerk.signedOut = true; clerk.user = null; clerk.session = null; },
  };
  return clerk;
}

export interface FakeRequest {
  method?: string;
  body?: string;
}

type FakeFetch = (url: string, init?: FakeRequest) => Promise<Response>;

export interface Browser {
  elements: Map<string, FakeElement>;
  fetched: string[];
  sent: { url: string; init: FakeRequest }[];
  replacedWith: string[];
  cookies: string[];
  start(): Promise<void>;
}

const PAGE_ELEMENT = /<\w+([^>]*?)\sid="([^"]+)"([^>]*)>/g;
const INLINE_SCRIPT = /<script nonce="[^"]+">([\s\S]*?)<\/script>/;

function buildPageElement(otherAttributes: string): FakeElement {
  const element = new FakeElement();
  const names = new Set(otherAttributes.split(/\s+/));
  element.hidden = names.has("hidden");
  element.disabled = names.has("disabled");
  return element;
}

export function openPage(html: string, clerk: FakeClerk | null, fetchFake: FakeFetch, globals: Record<string, unknown> = {}, pageUrl = "https://relay.example/"): Browser {
  const elements = new Map<string, FakeElement>();
  for (const [, before, id, after] of html.matchAll(PAGE_ELEMENT)) elements.set(id, buildPageElement(`${before} ${after}`));
  const fetched: string[] = [];
  const sent: { url: string; init: FakeRequest }[] = [];
  const replacedWith: string[] = [];
  const cookies: string[] = [];
  let onLoad: Listener = () => { throw new Error("no load listener"); };
  const location = Object.assign(new URL(pageUrl), {
    replace: (url: string) => { replacedWith.push(url); },
    reload: () => { replacedWith.push("reload"); },
  });
  const sandbox: Record<string, unknown> = {
    ...globals,
    ...(clerk === null ? {} : { Clerk: clerk }),
    console,
    addEventListener: (type: string, listener: Listener) => {
      if (type === "load") onLoad = listener;
    },
    location,
    fetch: (url: string, init?: FakeRequest) => {
      fetched.push(url);
      if (init?.method !== undefined) sent.push({ url, init });
      return fetchFake(url, init);
    },
    document: {
      getElementById: (id: string) => elements.get(id) ?? null,
      get cookie() { return cookies.join("; "); },
      set cookie(value: string) { cookies.push(value); },
    },
  };
  sandbox.window = sandbox;
  const script = INLINE_SCRIPT.exec(html)?.[1];
  if (!script) throw new Error("no inline script");
  vm.runInContext(script, vm.createContext(sandbox));
  return {
    elements, fetched, sent, replacedWith, cookies,
    start: async () => { await onLoad(); },
  };
}

export function reply(status: number, body: unknown): Promise<Response> {
  const text = typeof body === "string" ? body : JSON.stringify(body);
  return Promise.resolve(new Response(text, { status, headers: { "Content-Type": typeof body === "string" ? "text/plain" : "application/json" } }));
}

export function buildSignedOutReply(): Promise<Response> {
  return Promise.resolve(new Response(null, { status: 204 }));
}
