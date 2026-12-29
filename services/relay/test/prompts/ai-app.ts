import { execFileSync } from "node:child_process";
import { mkdtempSync, readFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const SERVER = "receptor";
const LONGEST_REPLY_MS = 300_000;
const MOST_OUTPUT_BYTES = 64 * 1024 * 1024;
const ACCOUNT_CONNECTIONS = ["apps", "plugins", "remote_plugin"];
const WITHOUT_ACCOUNT_CONNECTIONS = ACCOUNT_CONNECTIONS.flatMap((feature) => ["--disable", feature]);
const WITHOUT_CODING_REMINDERS = { CLAUDE_CODE_DISABLE_ATTACHMENTS: "1" };

export interface AiQuestion {
  text: string;
  system: string;
  model: string | null;
  serve: string[] | null;
  session: string | null;
}

export interface AiAnswer {
  reply: string;
  session: string;
}

export type AiAppName = keyof typeof AI_APPS;

export const AI_APPS = { claude: askClaude, codex: askCodex };

function askClaude({ text, system, model, serve, session }: AiQuestion): AiAnswer {
  const servers = { mcpServers: serve === null ? {} : { [SERVER]: { command: serve[0], args: serve.slice(1) } } };
  const output = run("claude", [
    "-p", text, "--verbose", "--output-format", "json", "--setting-sources", "", "--strict-mcp-config", "--mcp-config", JSON.stringify(servers),
    "--tools", "", "--allowedTools", `mcp__${SERVER}`, "--system-prompt", system,
    ...(model === null ? [] : ["--model", model]), ...(session === null ? [] : ["--resume", session]),
  ], WITHOUT_CODING_REMINDERS);
  const events = JSON.parse(output) as { type: string; mcp_servers?: { name: string }[]; result?: string; session_id: string }[];
  refuseRealServers(events.flatMap(({ mcp_servers }) => mcp_servers ?? []).map(({ name }) => name));
  const { result, session_id } = events.find(({ type }) => type === "result")!;
  return { reply: result ?? "", session: session_id };
}

function askCodex({ text, system, model, serve, session }: AiQuestion): AiAnswer {
  const connected = listAccountConnections(run("codex", [...WITHOUT_ACCOUNT_CONNECTIONS, "features", "list"]));
  if (connected.length > 0) throw new Error(`Nothing was asked: Codex can't show that ${connected.join(", ")} is off, so it could reach a real phone`);
  const replyPath = join(mkdtempSync(join(tmpdir(), "prompt-reply-")), "reply.txt");
  const setting = (key: string, value: unknown) => ["-c", `${key}=${JSON.stringify(value)}`];
  const output = run("codex", [
    "exec", ...(session === null ? [] : ["resume"]), "--json", ...WITHOUT_ACCOUNT_CONNECTIONS, "--ignore-user-config", "--skip-git-repo-check", "-o", replyPath,
    ...(model === null ? [] : ["-m", model]), ...setting("developer_instructions", system), ...setting("sandbox_mode", "read-only"), "--approvals-reviewer", "user",
    ...(serve === null ? [] : [
      ...setting(`mcp_servers.${SERVER}.command`, serve[0]), ...setting(`mcp_servers.${SERVER}.args`, serve.slice(1)),
      ...setting(`mcp_servers.${SERVER}.default_tools_approval_mode`, "approve"),
    ]),
    ...(session === null ? [] : [session]), text,
  ]);
  const events = output.split("\n").filter((line) => line.startsWith("{")).map((line) => JSON.parse(line) as { type: string; thread_id?: string; item?: { server?: string } });
  refuseRealServers(events.flatMap(({ item }) => item?.server ?? []));
  const started = events.find(({ type }) => type === "thread.started");
  return { reply: readFileSync(replyPath, "utf8"), session: started?.thread_id ?? session ?? "" };
}

export function listAccountConnections(features: string): string[] {
  const rows = features.split("\n").map((line) => line.trim().split(/\s+/));
  return ACCOUNT_CONNECTIONS.filter((feature) => !rows.some((row) => row[0] === feature && row.at(-1) === "false"));
}

export function refuseRealServers(servers: string[]): void {
  const real = [...new Set(servers)].filter((name) => name !== SERVER);
  if (real.length > 0) throw new Error(`The AI app had more than the pretend phone: ${real.join(", ")}`);
}

function run(command: string, args: string[], extraEnv: Record<string, string> = {}): string {
  return execFileSync(command, args, { env: { ...process.env, ...extraEnv }, cwd: mkdtempSync(join(tmpdir(), "prompt-run-")), encoding: "utf8", input: "", timeout: LONGEST_REPLY_MS, maxBuffer: MOST_OUTPUT_BYTES });
}
