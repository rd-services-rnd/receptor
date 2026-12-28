import { useEffect, useState } from "preact/hooks";

const TICK_MS = 10_000;

export function useNow(skewMs: number): number {
  const [nowMs, setNowMs] = useState(Date.now());
  useEffect(() => {
    const timer = setInterval(() => setNowMs(Date.now()), TICK_MS);
    return () => clearInterval(timer);
  }, []);
  useEffect(() => setNowMs(Date.now()), [skewMs]);
  return nowMs + skewMs;
}
