let skewMs = 0;

export function skipTestClock(ms: number): void {
  skewMs += ms;
}

export function readTestClockSkewMs(): number {
  return skewMs;
}

export function readTestClockMs(): number {
  return Date.now() + skewMs;
}
