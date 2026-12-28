let pendingCount = 0;

const subtle = crypto.subtle as unknown as Record<string, (...args: unknown[]) => Promise<unknown>>;
for (const name of ["sign", "verify", "digest", "importKey"]) {
  const run = subtle[name]!.bind(crypto.subtle);
  subtle[name] = async (...args) => {
    pendingCount++;
    try {
      return await run(...args);
    } finally {
      pendingCount--;
    }
  };
}

export const hasPendingCrypto = (): boolean => pendingCount > 0;
