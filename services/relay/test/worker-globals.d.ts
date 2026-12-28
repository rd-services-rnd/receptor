interface SubtleCrypto {
  importKey(format: string, key: Uint8Array, algorithm: string | object, isExtractable: boolean, usages: string[]): Promise<CryptoKey>;
  sign(algorithm: string | object, key: CryptoKey, bytes: Uint8Array): Promise<ArrayBuffer>;
  verify(algorithm: string | object, key: CryptoKey, signature: Uint8Array, bytes: Uint8Array): Promise<boolean>;
}

declare function clearTimeout(timer: ReturnType<typeof setTimeout> | null): void;
