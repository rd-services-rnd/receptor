export class FakeRateLimit implements RateLimit {
  readonly keys: string[] = [];
  private readonly counts = new Map<string, number>();

  constructor(private readonly allowed: number) {}

  async limit({ key }: RateLimitOptions): Promise<RateLimitOutcome> {
    this.keys.push(key);
    const count = this.counts.get(key) ?? 0;
    if (count >= this.allowed) return { success: false };
    this.counts.set(key, count + 1);
    return { success: true };
  }
}
