import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { parseArgs } from "node:util";
import { ToolSurface } from "../../src/sets/set-protocol.ts";
import { AI_APPS, type AiAnswer, type AiAppName } from "./ai-app.ts";
import { findJudgedProblems } from "./judge.ts";
import { readPhoneFile, readRecordedAnswers } from "./phone-file.ts";
import { openDevices, PretendServer, type ServedCall, type ServedPhones } from "./pretend-server.ts";
import { listProblems, listServedPhones, type Round, type RoundsFile } from "./round-checks.ts";

const { values: options } = parseArgs({
  options: {
    app: { type: "string", default: "claude" }, model: { type: "string" }, surface: { type: "string", default: ToolSurface.Named },
    round: { type: "string", multiple: true }, times: { type: "string", default: "1" }, out: { type: "string" }, judge: { type: "string" }, "judge-app": { type: "string" },
  },
});
const { always, rounds } = JSON.parse(readFileSync(new URL("rounds.json", import.meta.url), "utf8")) as RoundsFile;
if (options.out === undefined) throw new Error("--out takes a folder for the transcripts");
const app = readApp("app", options.app);
const judgeApp = readApp("judge-app", options["judge-app"] ?? app);
const folder = resolve(options.out);
const model = options.model ?? null;
mkdirSync(folder, { recursive: true });

function readApp(option: "app" | "judge-app", name: string): AiAppName {
  if (!Object.hasOwn(AI_APPS, name)) throw new Error(`--${option} takes ${Object.keys(AI_APPS).join(" or ")}`);
  return name as AiAppName;
}

function buildServe(phones: ServedPhones, callsPath: string): string[] {
  const path = (name: string) => fileURLToPath(new URL(name, import.meta.url));
  return [process.execPath, "--import", import.meta.resolve("tsx"), path("serve.ts"), JSON.stringify(phones), options.surface, callsPath];
}

async function readInstructions(phones: ServedPhones): Promise<string> {
  const server = new PretendServer(openDevices(phones), options.surface as ToolSurface);
  const { result } = await server.answer({ jsonrpc: "2.0", id: 1, method: "initialize" }) as { result: { instructions: string } };
  return result.instructions;
}

async function runRound(round: Round, attempt: number): Promise<string[]> {
  const files = Object.entries(listServedPhones(round, round.turns[0])).map(([device, { file }]) => ({ device, ...readPhoneFile(file) }));
  const [file] = files;
  const about = files.length === 1 ? file.about : files.map(({ device, about }) => `${device}: ${about}`).join("\n");
  const system = `You are a helpful assistant in a chat app. It is ${new Date(file.now ?? readRecordedAnswers(file.system).now).toUTCString().slice(0, 22)}, on the phone and here. Any other date you are given is wrong. Receptor's tools come with these instructions: ${await readInstructions(listServedPhones(round, round.turns[0]))}`;
  const problems: string[] = [];
  const transcript: object[] = [];
  let session: string | null = null;
  for (const [index, turn] of round.turns.entries()) {
    const callsPath = join(folder, `${round.name}-${attempt}-${index + 1}.calls.jsonl`);
    writeFileSync(callsPath, "");
    const answer: AiAnswer = AI_APPS[app]({ text: turn.say, system, model, serve: buildServe(listServedPhones(round, turn), callsPath), session });
    session = answer.session;
    const calls = readFileSync(callsPath, "utf8").split("\n").filter(Boolean).map((line) => JSON.parse(line) as ServedCall);
    const found = [
      ...listProblems(turn, always, calls, answer.reply),
      ...options.judge === undefined ? [] : findJudgedProblems(judgeApp, options.judge, [...always.asks ?? [], ...turn.asks ?? []], about, turn.say, calls, answer.reply),
    ];
    problems.push(...found.map((problem) => `turn ${index + 1}: ${problem}`));
    transcript.push({ say: turn.say, calls, reply: answer.reply, problems: found });
  }
  writeFileSync(join(folder, `${round.name}-${attempt}.json`), JSON.stringify({ app, model, surface: options.surface, transcript }, null, 2) + "\n");
  return problems;
}

const chosen = rounds.filter(({ name }) => options.round === undefined || options.round.includes(name));
if (chosen.length === 0) throw new Error("No round has that name");
for (const round of chosen) for (let attempt = 1; attempt <= Number(options.times); attempt++) {
  const problems = await runRound(round, attempt);
  console.log(`${problems.length === 0 ? "pass" : "FAIL"}  ${round.name} ${attempt}${problems.map((problem) => `\n      ${problem}`).join("")}`);
  if (problems.length > 0) process.exitCode = 1;
}
