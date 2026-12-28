import { useCallback, useEffect, useRef, useState } from "preact/hooks";
import { ApiPath, type Overview } from "../../../src/api/owner-api.ts";
import { getFromRelay } from "../api/owner-client.ts";

const POLL_MS = 15_000;
const FRESH_MS = 3_000;

export type OverviewState =
  | { kind: "reading" }
  | { kind: "failed" }
  | { kind: "read"; overview: Overview; isOutOfDate: boolean };

export interface OverviewFeed {
  state: OverviewState;
  skewMs: number;
  refresh: () => Promise<void>;
}

function isOverview(value: Overview): boolean {
  return Array.isArray(value.phones) && Array.isArray(value.agents) && typeof value.atMs === "number" && typeof value.usage === "object";
}

export function useOverviewFeed(): OverviewFeed {
  const [state, setState] = useState<OverviewState>({ kind: "reading" });
  const [skewMs, setSkewMs] = useState(0);
  const latest = useRef({ turn: 0, startedAtMs: 0, isReading: false });

  const refresh = useCallback(async () => {
    const turn = ++latest.current.turn;
    latest.current.startedAtMs = Date.now();
    latest.current.isReading = true;
    const answer = await getFromRelay<Overview>(ApiPath.Overview);
    if (turn !== latest.current.turn) return;
    latest.current.isReading = false;
    if (answer.kind === "answered" && isOverview(answer.value)) {
      setSkewMs(answer.value.atMs - Date.now());
      return setState({ kind: "read", overview: answer.value, isOutOfDate: false });
    }
    setState((before) => before.kind === "read" ? { ...before, isOutOfDate: true } : { kind: "failed" });
  }, []);

  useEffect(() => {
    const refreshIfDue = (dueMs: number) => {
      const { isReading, startedAtMs } = latest.current;
      if (document.visibilityState === "visible" && !isReading && Date.now() - startedAtMs >= dueMs) void refresh();
    };
    const onReturn = () => refreshIfDue(FRESH_MS);
    void refresh();
    const timer = setInterval(() => refreshIfDue(POLL_MS), FRESH_MS);
    document.addEventListener("visibilitychange", onReturn);
    addEventListener("focus", onReturn);
    return () => {
      clearInterval(timer);
      document.removeEventListener("visibilitychange", onReturn);
      removeEventListener("focus", onReturn);
    };
  }, [refresh]);

  return { state, skewMs, refresh };
}
