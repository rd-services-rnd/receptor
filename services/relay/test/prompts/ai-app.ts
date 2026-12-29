import { execFileSync } from "node:child_process";
import { mkdtempSync, readFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";

const SERVER = "receptor";
const LONGEST_REPLY_MS = 300_000;
const MOST_OUTPUT_BYTES = 64 * 1024 * 1024;
const ACCOUNT_CONNECTIONS = ["apps", "plugins", "remote_plugin"];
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
    "-p", text, "--output-format", "json", "--setting-sources", "", "--strict-mcp-config", "--mcp-config", JSON.stringify(servers),
    "--tools", "", "--allowedTools", `mcp__${SERVER}`, "--system-prompt", system,
    ...(model === null ? [] : ["--model", model]), ...(session === null ? [] : ["--resume", session]),
  ], WITHOUT_CODING_REMINDERS);
  const { result, session_id } = JSON.parse(output) as { result: string; session_id: string };
  return { reply: result, session: session_id };
}

function askCodex({ text, system, model, serve, session }: AiQuestion): AiAnswer {
  const replyPath = join(mkdtempSync(join(tmpdir(), "prompt-reply-")), "reply.txt");
  const setting = (key: string, value: unknown) => ["-c", `${key}=${JSON.stringify(value)}`];
  const output = run("codex", [
    "exec", ...(session === null ? [] : ["resume"]), "--json", ...ACCOUNT_CONNECTIONS.flatMap((feature) => ["--disable", feature]), "--ignore-user-config", "--skip-git-repo-check", "-o", replyPath,
    ...(model === null ? [] : ["-m", model]), ...setting("developer_instructions", system), ...setting("sandbox_mode", "read-only"),
    ...(serve === null ? [] : [
      ...setting(`mcp_servers.${SERVER}.command`, serve[0]), ...setting(`mcp_servers.${SERVER}.args`, serve.slice(1)),
      ...setting(`mcp_servers.${SERVER}.default_tools_approval_mode`, "approve"),
    ]),
    ...(session === null ? [] : [session]), text,
  ]);
  const started = output.split("\n").filter((line) => line.startsWith("{")).map((line) => JSON.parse(line) as { type: string; thread_id?: string }).find(({ type }) => type === "thread.started");
  return { reply: readFileSync(replyPath, "utf8"), session: started?.thread_id ?? session ?? "" };
}

function run(command: string, args: string[], extraEnv: Record<string, string> = {}): string {
  return execFileSync(command, args, { env: { ...process.env, ...extraEnv }, cwd: mkdtempSync(join(tmpdir(), "prompt-run-")), encoding: "utf8", input: "", timeout: LONGEST_REPLY_MS, maxBuffer: MOST_OUTPUT_BYTES });
}
