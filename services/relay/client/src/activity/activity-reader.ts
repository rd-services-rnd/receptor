import { useCallback, useEffect, useRef, useState } from "preact/hooks";
import type { ActivityEntry } from "../../../src/api/owner-api.ts";
import { isReadProblem, readFromPhone, type ReadProblem } from "../api/phone-read.ts";
import { toPhoneActivityPath } from "../phones/phone-paths.ts";
import { type ReadEntry, readEntry } from "./entry-text.ts";

export interface ActivityReading {
  value: { atMs: number; entries: ReadEntry[]; hasMore: boolean; pages: number } | null;
  problem: ReadProblem | null;
  isReading: boolean;
  isReadingOlder: boolean;
}

export interface ActivityReader extends ActivityReading {
  read: () => Promise<void>;
  readOlder: () => Promise<void>;
}

const UNREAD: ActivityReading = { value: null, problem: null, isReading: false, isReadingOlder: false };

function toReadEntries(entries: readonly ActivityEntry[]): ReadEntry[] {
  return entries.map(readEntry).sort((a, b) => b.seq - a.seq);
}

export function useActivity(phoneId: string, isAllowed: boolean): ActivityReader {
  const [reading, setReading] = useState<ActivityReading>(UNREAD);
  const turn = useRef(0);
  const load = useCallback(async (beforeSeq: number | null) => {
    if (!isAllowed) return;
    const current = ++turn.current;
    setReading((before) => ({ ...before, isReading: beforeSeq === null, isReadingOlder: beforeSeq !== null }));
    const result = await readFromPhone<{ entries: ActivityEntry[]; hasMore: boolean }>(toPhoneActivityPath(phoneId, beforeSeq));
    if (current !== turn.current) return;
    setReading(({ value }) => {
      if (isReadProblem(result)) return { value, problem: result, isReading: false, isReadingOlder: false };
      const page = toReadEntries(result.entries);
      const isOlder = beforeSeq !== null && value !== null;
      return {
        value: { atMs: isOlder ? value.atMs : result.atMs, entries: isOlder ? [...value.entries, ...page] : page, hasMore: result.hasMore, pages: isOlder ? value.pages + 1 : 1 },
        problem: null, isReading: false, isReadingOlder: false,
      };
    });
  }, [phoneId, isAllowed]);
  useEffect(() => {
    void load(null);
    return () => { turn.current++; };
  }, [load]);
  const oldestSeq = reading.value?.entries.at(-1)?.seq ?? null;
  const read = useCallback(() => load(null), [load]);
  const readOlder = useCallback(() => load(oldestSeq), [load, oldestSeq]);
  return { ...reading, read, readOlder };
}
