import assert from "node:assert/strict";
import type { Page } from "playwright-core";
import type { Overview } from "../../../src/api/owner-api.ts";
import { CLAUDE, GATEWAY } from "./hosts.ts";
import type { BrowserSetup, OwnerBrowser } from "./owner-browser.ts";
import type { RelayWorld, TestOwner } from "./relay-world.ts";
import type { AgentTokens, ScriptedAgent } from "./scripted-agent.ts";
import type { ScriptedPhone } from "./scripted-phone.ts";

export { CLAUDE };
export const CODEX = "https://codex.agent.localhost/client";

export const CURSOR = "https://cursor.agent.localhost/client";

export interface DashboardOwnerSetup {
  phones?: string[];
  clients?: string[];
}

export interface SignedInAgent {
  id: string;
  agent: ScriptedAgent;
  tokens: AgentTokens;
}

export class DashboardOwner {
  readonly problems: string[] = [];
  private browser: OwnerBrowser | null = null;

  private constructor(readonly owner: TestOwner, readonly phones: ScriptedPhone[], readonly agents: SignedInAgent[]) {}

  static async create(world: RelayWorld, { phones: names = ["Pixel"], clients = [CLAUDE] }: DashboardOwnerSetup = {}): Promise<DashboardOwner> {
    const owner = world.createOwner();
    const phones: ScriptedPhone[] = [];
    for (const name of names) phones.push(await owner.addPhone(name));
    const agents: SignedInAgent[] = [];
    for (const client of clients) {
      const agent = owner.createAgent(client);
      const tokens = await agent.signIn(owner.cookie, phones.map(({ id }) => id));
      const known = new Set(agents.map(({ id }) => id));
      const { agents: listed } = await readOverview(owner);
      agents.push({ id: listed.find(({ id }) => !known.has(id))!.id, agent, tokens });
    }
    return new DashboardOwner(owner, phones, agents);
  }

  async open(path: string, setup?: BrowserSetup): Promise<Page> {
    this.browser = await this.owner.openBrowser(setup);
    const { page } = this.browser;
    page.on("console", (message) => { if (message.type() === "error") this.problems.push(message.text()); });
    page.on("pageerror", (error) => this.problems.push(error.message));
    await page.goto(GATEWAY + path);
    return page;
  }

  readOverview(): Promise<Overview> {
    return readOverview(this.owner);
  }

  async close(): Promise<void> {
    await this.browser?.close();
    assert.deepEqual(this.problems, []);
  }
}

async function readOverview(owner: TestOwner): Promise<Overview> {
  return await (await owner.get("/api/overview")).json() as Overview;
}

export async function confirm(page: Page, button: string): Promise<void> {
  await page.getByRole("dialog").getByRole("button", { name: button, exact: true }).click();
}

export async function readNotice(page: Page): Promise<string[]> {
  const strip = page.locator(".strip").first();
  await strip.waitFor();
  return strip.locator("p").allInnerTexts();
}
