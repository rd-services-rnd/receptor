export const ISSUER = "https://clerk.example.test";
export const JWKS_URL = `${ISSUER}/.well-known/jwks.json`;
export const GATEWAY_ORIGIN = "https://mcp.gateway.test";
export const KID = "test-kid";

const pair = await crypto.subtle.generateKey(
  { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
  true, ["sign", "verify"],
) as CryptoKeyPair;
const other = await crypto.subtle.generateKey(
  { name: "RSASSA-PKCS1-v1_5", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]), hash: "SHA-256" },
  true, ["sign", "verify"],
) as CryptoKeyPair;

export const PUBLIC_JWK = { ...(await crypto.subtle.exportKey("jwk", pair.publicKey)), kid: KID, alg: "RS256", use: "sig" };

function toBase64Url(bytes: Uint8Array): string {
  return btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function encodeJson(value: unknown): string {
  return toBase64Url(new TextEncoder().encode(JSON.stringify(value)));
}

export interface TokenOptions {
  claims?: Record<string, unknown>;
  header?: Record<string, unknown>;
  signWithOtherKey?: boolean;
}

export async function signOwnerToken(sub: string, options: TokenOptions = {}): Promise<string> {
  const nowSeconds = Math.floor(Date.now() / 1000);
  const header = encodeJson({ alg: "RS256", typ: "JWT", kid: KID, ...options.header });
  const payload = encodeJson({ iss: ISSUER, sub, azp: GATEWAY_ORIGIN, iat: nowSeconds, nbf: nowSeconds - 5, exp: nowSeconds + 60, ...options.claims });
  const key = options.signWithOtherKey ? other.privateKey : pair.privateKey;
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, new TextEncoder().encode(`${header}.${payload}`));
  return `${header}.${payload}.${toBase64Url(new Uint8Array(signature))}`;
}

export function serveJwks(): () => void {
  const original = globalThis.fetch;
  globalThis.fetch = (async (input: string | URL | Request) => {
    const url = String(input instanceof Request ? input.url : input);
    if (url === JWKS_URL) return new Response(JSON.stringify({ keys: [PUBLIC_JWK] }), { headers: { "Content-Type": "application/json" } });
    return new Response("not found", { status: 404 });
  }) as typeof globalThis.fetch;
  return () => { globalThis.fetch = original; };
}
