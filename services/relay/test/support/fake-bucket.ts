export class FakeBucket {
  readonly reads: string[] = [];
  private readonly objects = new Map<string, Uint8Array>();

  put(key: string, value: string | Uint8Array): void {
    this.objects.set(key, typeof value === "string" ? new TextEncoder().encode(value) : value);
  }

  async get(key: string) {
    this.reads.push(key);
    const bytes = this.objects.get(key);
    if (bytes === undefined) return null;
    return {
      size: bytes.byteLength,
      get body() { return new Blob([bytes]).stream(); },
      json: async () => JSON.parse(new TextDecoder().decode(bytes)) as unknown,
    };
  }
}
