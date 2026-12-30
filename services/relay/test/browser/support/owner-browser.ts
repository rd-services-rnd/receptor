import type { Browser, BrowserContext, Page, Route } from "playwright-core";
import { AGENT_APP, CLERK, GATEWAY, isTestHost } from "./hosts.ts";
import { ROUTE_KEY } from "./relay-process.ts";
import { signClerkToken, signRelaySession } from "./sign-in-issuer.ts";

export interface BrowserSetup {
  width?: number;
  height?: number;
  isSignedIn?: boolean;
  userAgent?: string;
}

export interface OwnerIdentity { subject: string; email: string }

export interface PostSeen { path: string; origin: string | undefined; status: number }

const SESSION_COOKIE = "__Host-receptor";
const ANY_ORIGIN = { "access-control-allow-origin": "*" };

function buildClerkStub(subject: string, email: string, isSignedIn: boolean): string {
  return `(() => {
  const listeners = [];
  let user = ${isSignedIn} ? buildUser() : null;
  function buildUser() {
    return { id: ${JSON.stringify(subject)}, primaryEmailAddress: { emailAddress: ${JSON.stringify(email)} }, async delete() { await fetch("${CLERK}/test/deleted"); user = null; } };
  }
  async function getToken() {
    const token = await (await fetch("${CLERK}/test/token")).text();
    document.cookie = "__session=" + token + "; Path=/; Secure; SameSite=Lax";
    return token;
  }
  window.Clerk = {
    get user() { return user; },
    get session() { return user ? { getToken } : null; },
    async load() { if (user) await getToken(); },
    async signOut() { user = null; await fetch("${CLERK}/test/signed-out"); document.cookie = "__session=; Max-Age=0; Path=/; Secure"; },
    addListener(listener) { listeners.push(listener); },
    mountSignIn(element) {
      const button = document.createElement("button");
      button.type = "button";
      button.textContent = "Sign in with the test account";
      button.addEventListener("click", async () => { user = buildUser(); await fetch("${CLERK}/test/signed-in"); await getToken(); for (const listener of listeners) listener({ user, session: window.Clerk.session }); });
      element.replaceChildren(button);
    },
  };
})();`;
}

export class OwnerBrowser {
  readonly posts: PostSeen[] = [];
  readonly problems: string[] = [];
  isAccountDeleted = false;
  private isClerkSignedIn = true;

  private constructor(readonly context: BrowserContext, readonly page: Page, private readonly owner: OwnerIdentity) {}

  static async open(browser: Browser, owner: OwnerIdentity, setup: BrowserSetup = {}): Promise<OwnerBrowser> {
    const context = await browser.newContext({
      viewport: { width: setup.width ?? 1440, height: setup.height ?? 900 }, ignoreHTTPSErrors: true, colorScheme: "light",
      timezoneId: "Australia/Melbourne", locale: "en-AU", ...(setup.userAgent !== undefined && { userAgent: setup.userAgent }),
    });
    context.setDefaultTimeout(15_000);
    await context.route((url) => !isTestHost(url.hostname), (route) => route.abort());
    const opened = new OwnerBrowser(context, await context.newPage(), owner);
    opened.isClerkSignedIn = setup.isSignedIn ?? true;
    await context.route(`${CLERK}/**`, (route) => opened.answerForClerk(route));
    await context.route(`${AGENT_APP}/**`, (route) => route.fulfill({ contentType: "text/html", body: "<!doctype html><html lang=\"en\"><title>Agent app</title><h1>Back in the agent app</h1></html>" }));
    if (setup.isSignedIn ?? true) await opened.saveSession();
    opened.watch(opened.page);
    return opened;
  }

  async openTab(): Promise<Page> {
    const page = await this.context.newPage();
    this.watch(page);
    return page;
  }

  async saveSession(): Promise<void> {
    const value = signRelaySession(this.owner.subject, this.owner.email, ROUTE_KEY);
    await this.context.addCookies([{ name: SESSION_COOKIE, value, url: GATEWAY, secure: true, httpOnly: true, sameSite: "Lax" }]);
  }

  async endSession(): Promise<void> {
    await this.context.clearCookies({ name: SESSION_COOKIE });
  }

  async findCookie(name: string) {
    return (await this.context.cookies(GATEWAY)).find((cookie) => cookie.name === name);
  }

  async close(): Promise<void> {
    await this.context.close();
  }

  private watch(page: Page): void {
    page.on("pageerror", (error) => this.problems.push(error.message));
    page.on("response", async (response) => {
      const request = response.request();
      if (request.method() !== "POST" || !response.url().startsWith(GATEWAY)) return;
      const url = new URL(response.url());
      const seen: PostSeen = { path: url.pathname + url.search, origin: undefined, status: response.status() };
      this.posts.push(seen);
      seen.origin = (await request.allHeaders()).origin;
    });
  }

  private async answerForClerk(route: Route): Promise<void> {
    const { pathname } = new URL(route.request().url());
    if (pathname === "/test/token") return route.fulfill({ body: signClerkToken(this.owner.subject, this.owner.email), headers: ANY_ORIGIN });
    if (pathname === "/test/signed-in") this.isClerkSignedIn = true;
    if (pathname === "/test/signed-out") this.isClerkSignedIn = false;
    if (pathname === "/test/deleted") this.isAccountDeleted = true;
    const isClerkScript = pathname.includes("clerk.browser");
    return route.fulfill({ contentType: "text/javascript", headers: ANY_ORIGIN, body: isClerkScript ? buildClerkStub(this.owner.subject, this.owner.email, this.isClerkSignedIn) : "" });
  }
}
