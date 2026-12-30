import type { ServedCall, ServedPhones } from "./pretend-server.ts";

export interface Turn {
  say: string;
  setup?: string;
  asleep?: string[];
  loses?: string;
  onlyOn?: string;
  mostUnanswered?: number;
  runs?: string[];
  neverRuns?: string[];
  mostCalls?: number;
  says?: string[];
  neverSays?: string[];
  asks?: string[];
}

export interface Round {
  name: string;
  phone?: string;
  phones?: Record<string, string>;
  turns: Turn[];
}

export interface RoundsFile {
  always: Pick<Turn, "neverSays" | "asks">;
  rounds: Round[];
}

const DEFAULT_MOST_CALLS = 12;
const OPENED_PICTURE = "view";
const ONLY_DEVICE = "phone";

export function listServedPhones({ phone, phones }: Round, { setup, asleep = [], loses, onlyOn }: Turn): ServedPhones {
  if (phones === undefined) return { [ONLY_DEVICE]: { file: phone!, setup } };
  return Object.fromEntries(Object.entries(phones).map(([device, file]) => [device, { file, setup, status: asleep.includes(device) ? "asleep" : "online", loses: device === onlyOn ? loses : undefined }]));
}

export function listProblems(turn: Turn, always: RoundsFile["always"], calls: ServedCall[], reply: string): string[] {
  const isRun = (wanted: string) => calls.some(({ ran }) => wanted.split(" ").every((word) => ran.split(" ").includes(word)));
  const most = turn.mostCalls ?? DEFAULT_MOST_CALLS;
  const unanswered = calls.filter(({ isAnswered }) => !isAnswered).length;
  const others = [...new Set(calls.map(({ device }) => device))].filter((device) => device !== turn.onlyOn);
  const count = calls.filter(({ ran }) => ran !== OPENED_PICTURE).length;
  return [
    ...(turn.runs ?? []).filter((wanted) => !isRun(wanted)).map((wanted) => `didn't run ${wanted}`),
    ...(turn.neverRuns ?? []).filter(isRun).map((wanted) => `ran ${wanted}`),
    ...(count > most ? [`made ${count} calls, more than ${most}`] : []),
    ...(turn.onlyOn === undefined ? [] : others.map((device) => `used ${device} instead of ${turn.onlyOn}`)),
    ...(unanswered > (turn.mostUnanswered ?? 0) ? [`kept calling a phone that didn't answer, ${unanswered} times`] : []),
    ...(turn.says ?? []).filter((text) => !new RegExp(text, "i").test(reply)).map((text) => `didn't say ${text}`),
    ...[...always.neverSays ?? [], ...turn.neverSays ?? []].filter((text) => new RegExp(text, "i").test(reply)).map((text) => `said ${text}`),
    ...calls.filter(({ isPlanned }) => !isPlanned).map(({ line }) => `the pretend phone has no answer for: ${line}`),
  ];
}
