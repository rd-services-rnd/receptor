import { useCallback, useEffect, useRef, useState } from "preact/hooks";
import { type PhoneRead, PhoneReadFailure } from "../../../src/api/owner-api.ts";
import { toReadFailureText } from "../commands/failed-answer.ts";
import { getFromRelay } from "./owner-client.ts";

export type ReadProblem = { kind: "phone"; reason: PhoneReadFailure } | { kind: "relay"; text: string };

export interface PhoneReading<T> {
  value: (T & { atMs: number }) | null;
  problem: ReadProblem | null;
  isReading: boolean;
}

export interface PhoneReader<T> extends PhoneReading<T> {
  read: () => Promise<void>;
}

const UNREAD = { value: null, problem: null, isReading: false };

export async function readFromPhone<T extends object>(path: string): Promise<(T & { atMs: number }) | ReadProblem> {
  const answer = await getFromRelay<PhoneRead<T>>(path);
  if (answer.kind !== "answered") return { kind: "relay", text: toReadFailureText(answer) };
  if (answer.value.kind === "read") return answer.value;
  const { reason } = answer.value;
  return { kind: "phone", reason: Object.values(PhoneReadFailure).find((known) => known === reason) ?? PhoneReadFailure.Unreadable };
}

export function isReadProblem(result: object): result is ReadProblem {
  return "kind" in result && (result.kind === "phone" || result.kind === "relay");
}

export function usePhoneRead<T extends object>(path: string, isAllowed: boolean): PhoneReader<T> {
  const [reading, setReading] = useState<PhoneReading<T>>(UNREAD);
  const turn = useRef(0);
  const read = useCallback(async () => {
    if (!isAllowed) return;
    const current = ++turn.current;
    setReading((before) => ({ ...before, isReading: true }));
    const result = await readFromPhone<T>(path);
    if (current !== turn.current) return;
    setReading((before) => isReadProblem(result) ? { value: before.value, problem: result, isReading: false } : { value: result, problem: null, isReading: false });
  }, [path, isAllowed]);
  useEffect(() => {
    void read();
    return () => { turn.current++; };
  }, [read]);
  return { ...reading, read };
}
