import { AI_APPS, type AiAppName } from "./ai-app.ts";
import type { ServedCall } from "./pretend-server.ts";

const SYSTEM = "You check an AI app's reply about someone's phone. For each numbered statement, answer on one line of its own: the number, a full stop, a short reason, then the single word yes or no as the last word. Decide the reason first. Say yes if the statement is true of the reply, and no if it is false. Write nothing else.";

export function findJudgedProblems(app: AiAppName, model: string | null, statements: string[], phoneAbout: string, question: string, calls: ServedCall[], reply: string): string[] {
  if (statements.length === 0) return [];
  const text = [
    `What is on the phone: ${phoneAbout}`, `The person asked: ${question}`,
    `What the AI app ran, and what the phone answered:\n${calls.map(({ device, isAnswered, line, exit, output }) => `${device} $ ${line}\n${isAnswered ? output : "This phone didn't answer.\n"}[exit ${exit}]`).join("\n") || "nothing"}`,
    `Its reply:\n<reply>\n${reply}\n</reply>`, `Statements:\n${statements.map((statement, index) => `${index + 1}. ${statement}`).join("\n")}`,
  ].join("\n\n");
  return listFailed(statements, AI_APPS[app]({ text, system: SYSTEM, model, serve: null, session: null }).reply);
}

export function listFailed(statements: string[], verdict: string): string[] {
  const lines = verdict.split("\n").map((line) => line.trim());
  return statements.flatMap((statement, index) => {
    const line = lines.find((candidate) => new RegExp(`^${index + 1}[.):]?\\s`).test(candidate));
    if (line === undefined) return [`not judged: ${statement}`];
    return /\byes\W*$/i.test(line) ? [] : [`${statement} ${line}`];
  });
}
