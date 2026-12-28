import { readFile } from "node:fs/promises";
import { join } from "node:path";
import { type Browser, type BrowserContext, chromium, type Page, type Route } from "playwright-core";
import { ApiPath, PhoneResult, type Overview, PagePath } from "../../../src/api/owner-api.ts";
import { serveDashboard, serveMissingDashboardPage, SHELL_PATH } from "../../../src/dashboard/dashboard-page.ts";
import type { SignedInRequest } from "../../../src/owner/owner-request.ts";
import { buildClientOnce } from "./client-files.ts";
import { GATEWAY, isTestHost } from "./hosts.ts";
import { ACTIVITY_NEWEST, ACTIVITY_OLDER, buildOverview, CONNECTIONS_READ, HISTORY, PIXEL, PLANS } from "./owner-api-fixtures.ts";

export interface ApiRequest { method: string; path: string; query: URLSearchParams; body: unknown }
export type ApiAnswer = { status?: number; body: unknown } | "unreachable" | "never";
export type ApiHandler = (request: ApiRequest) => ApiAnswer | Promise<ApiAnswer>;

export interface DashboardSetup {
  path?: string;
  width?: number;
  height?: number;
  pixelRatio?: number;
  overview?: Overview;
  answers?: Partial<Record<string, ApiHandler>>;
  outsideScripts?: Record<string, string>;
  checkoutSources?: { scriptSrc: string[]; connectSrc: string[]; frameSrc: string[] };
}

const CONTENT_TYPES: Record<string, string> = { js: "text/javascript", css: "text/css", svg: "image/svg+xml" };
const DASHBOARD_PATH = /^\/(agents(\/[\w-]+)?|phones\/[\w-]+(\/[\w-]+)?|plan|settings|link-phone)?$/;

export const reply = (body: unknown, status = 200): ApiHandler => () => ({ status, body });

export const cutOffAll: ApiHandler = ({ body }) => ({ body: { agents: (body as { agentIds: string[] }).agentIds.map((agentId) => ({ agentId, isFound: true, isCutOff: true, phones: [{ phoneId: PIXEL, result: PhoneResult.Done }] })) } });

const DEFAULT_ANSWERS: Partial<Record<string, ApiHandler>> = {
  [ApiPath.PhoneConnections]: reply(CONNECTIONS_READ),
  [ApiPath.PhoneActivity]: ({ query }) => ({ body: query.has("before") ? ACTIVITY_OLDER : ACTIVITY_NEWEST }),
  [ApiPath.PhoneHistory]: reply(HISTORY),
  [ApiPath.Plans]: reply(PLANS),
};

async function buildShellReply(path: string, checkoutSources: DashboardSetup["checkoutSources"]): Promise<Response> {
  const shell = await readFile(join(await buildClientOnce(), SHELL_PATH));
  const env = { ASSETS: { fetch: async () => new Response(shell) }, ...(checkoutSources === undefined ? {} : { plans: { checkoutSources } }) };
  const request = { env, url: new URL(path, GATEWAY) } as unknown as SignedInRequest;
  return DASHBOARD_PATH.test(path) ? serveDashboard(request) : serveMissingDashboardPage(request);
}

export class Dashboard {
  readonly requests: ApiRequest[] = [];
  readonly problems: string[] = [];
  readonly left: string[] = [];
  overview: Overview;
  readonly answers: Partial<Record<string, ApiHandler>>;

  private constructor(readonly context: BrowserContext, readonly page: Page, private readonly setup: DashboardSetup) {
    this.overview = setup.overview ?? buildOverview();
    this.answers = { ...DEFAULT_ANSWERS, [ApiPath.Overview]: () => ({ body: this.overview }), ...setup.answers };
  }

  static async open(browser: Browser, setup: DashboardSetup = {}): Promise<Dashboard> {
    const context = await browser.newContext({
      viewport: { width: setup.width ?? 1440, height: setup.height ?? 900 }, deviceScaleFactor: setup.pixelRatio ?? 1, colorScheme: "light", timezoneId: "Australia/Melbourne", locale: "en-AU", reducedMotion: "reduce",
    });
    const dashboard = new Dashboard(context, await context.newPage(), setup);
    await context.route((url) => !isTestHost(url.hostname), (route) => {
      const script = setup.outsideScripts?.[route.request().url()];
      return script === undefined ? route.abort() : route.fulfill({ contentType: "text/javascript", body: script });
    });
    await context.route(`${GATEWAY}/**`, (route) => dashboard.answer(route));
    dashboard.page.on("pageerror", (error) => dashboard.problems.push(error.message));
    dashboard.page.on("console", (message) => { if (["error", "warning"].includes(message.type())) dashboard.problems.push(message.text()); });
    await dashboard.page.goto(GATEWAY + (setup.path ?? PagePath.Phones));
    return dashboard;
  }

  listCommands(): ApiRequest[] {
    return this.requests.filter(({ method }) => method === "POST");
  }

  async close(): Promise<void> {
    await this.context.close();
  }

  private async answer(route: Route): Promise<void> {
    const request = route.request();
    const url = new URL(request.url());
    if (url.pathname.startsWith("/api/")) return this.answerApi(route, url);
    if (url.pathname.startsWith("/assets/")) {
      const extension = url.pathname.split(".").at(-1) ?? "";
      return route.fulfill({ body: await readFile(join(await buildClientOnce(), url.pathname)), contentType: CONTENT_TYPES[extension] });
    }
    if (url.pathname.startsWith("/signin") || url.pathname === "/delete-account" || url.pathname === "/signout") {
      this.left.push(`${request.method()} ${url.pathname}${url.search}`);
      return route.fulfill(url.pathname === "/signout" ? { json: { next: "/signin?next=%2F" } } : { contentType: "text/html", body: "<!doctype html><html lang=\"en\"><title>Elsewhere</title><h1>Elsewhere</h1></html>" });
    }
    const shell = await buildShellReply(url.pathname, this.setup.checkoutSources);
    return route.fulfill({ status: shell.status, headers: Object.fromEntries(shell.headers), body: await shell.text() });
  }

  private async answerApi(route: Route, url: URL): Promise<void> {
    const request = route.request();
    const asked: ApiRequest = { method: request.method(), path: url.pathname, query: url.searchParams, body: request.headers()["content-type"]?.includes("json") ? request.postDataJSON() : request.postData() };
    this.requests.push(asked);
    const answer = await (this.answers[url.pathname] ?? reply({ error: "not_set_up" }, 404))(asked);
    if (answer === "never") return;
    if (answer === "unreachable") return route.abort();
    return route.fulfill({ status: answer.status ?? 200, json: answer.body });
  }
}

export async function onDashboard(browser: Browser, setup: DashboardSetup, check: (dashboard: Dashboard) => Promise<void>): Promise<void> {
  const dashboard = await Dashboard.open(browser, setup);
  try { await check(dashboard); } finally { await dashboard.close(); }
}

export function launchBrowser(): Promise<Browser> {
  return chromium.launch({ args: ["--no-proxy-server", "--disable-dev-shm-usage", "--host-resolver-rules=MAP * ~NOTFOUND"] });
}
