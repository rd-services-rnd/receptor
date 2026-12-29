import type { PhoneCallRecord } from "./pretend-phone.ts";

export interface Turn {
  say: string;
  setup?: string;
  runs?: string[];
  neverRuns?: string[];
  mostCalls?: number;
  says?: string[];
  neverSays?: string[];
  asks?: string[];
}

export interface Round {
  name: string;
  phone: string;
  turns: Turn[];
}

export interface RoundsFile {
  always: Pick<Turn, "neverSays" | "asks">;
  rounds: Round[];
}

const DEFAULT_MOST_CALLS = 12;

export function listProblems(turn: Turn, always: RoundsFile["always"], calls: PhoneCallRecord[], reply: string): string[] {
  const isRun = (wanted: string) => calls.some(({ ran }) => wanted.split(" ").every((word) => ran.split(" ").includes(word)));
  const most = turn.mostCalls ?? DEFAULT_MOST_CALLS;
  return [
    ...(turn.runs ?? []).filter((wanted) => !isRun(wanted)).map((wanted) => `didn't run ${wanted}`),
    ...(turn.neverRuns ?? []).filter(isRun).map((wanted) => `ran ${wanted}`),
    ...(calls.length > most ? [`made ${calls.length} calls, more than ${most}`] : []),
    ...(turn.says ?? []).filter((text) => !new RegExp(text, "i").test(reply)).map((text) => `didn't say ${text}`),
    ...[...always.neverSays ?? [], ...turn.neverSays ?? []].filter((text) => new RegExp(text, "i").test(reply)).map((text) => `said ${text}`),
    ...calls.filter(({ isPlanned }) => !isPlanned).map(({ line }) => `the pretend phone has no answer for: ${line}`),
  ];
}
