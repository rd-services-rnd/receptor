import { decodeBase64Url, encodeBase64Url, hmacSha256Hex, isJsonObject, isSameHex } from "../shared/logic.ts";
import { removeUnseen } from "../shared/client-name.ts";

export const CLIENTS_PATH = "/clients/";
export const REGISTER_BODY_MAX_BYTES = 8 * 1024;
const REDIRECTS_MAX = 10;
const REDIRECT_MAX_CHARS = 512;
const NAME_MAX_CHARS = 100;
const UNNAMED_CLIENT = "An unnamed app";
const SIGNING_CONTEXT = "receptor-client-document:";
const LOOPBACK_HOSTS = new Set(["localhost", "127.0.0.1", "[::1]"]);
const DOCUMENT_ID = /^([A-Za-z0-9_-]+)\.([0-9a-f]{64})$/;

export interface ClientDocument {
  client_id: string;
  client_name: string;
  redirect_uris: string[];
  token_endpoint_auth_method: "none";
  grant_types: string[];
  response_types: string[];
}

interface SignedClient {
  n: string;
  r: string[];
}

export type RegistrationInput = { kind: "client"; client: SignedClient } | { kind: "refused"; error: string; description: string };

export function parseRegistration(body: string): RegistrationInput {
  let value: unknown;
  try {
    value = JSON.parse(body);
  } catch {
    console.warn("Client registration unreadable");
    return refuse("invalid_client_metadata", "The body must be a JSON object");
  }
  if (!isJsonObject(value)) return refuse("invalid_client_metadata", "The body must be a JSON object");
  const { client_name: name, redirect_uris: redirects } = value;
  if (name !== undefined && typeof name !== "string") return refuse("invalid_client_metadata", "client_name must be text");
  if (!Array.isArray(redirects) || redirects.length === 0 || redirects.length > REDIRECTS_MAX) {
    return refuse("invalid_redirect_uri", `redirect_uris must list 1 to ${REDIRECTS_MAX} addresses`);
  }
  if (!redirects.every(isAllowedRedirect)) return refuse("invalid_redirect_uri", "Each redirect must be https, or http on this computer");
  return { kind: "client", client: { n: removeUnseen(name ?? "").trim().slice(0, NAME_MAX_CHARS) || UNNAMED_CLIENT, r: redirects } };
}

function refuse(error: string, description: string): RegistrationInput {
  return { kind: "refused", error, description };
}

function isAllowedRedirect(value: unknown): value is string {
  if (typeof value !== "string" || value.length > REDIRECT_MAX_CHARS) return false;
  try {
    const url = new URL(value);
    return !url.hash && (url.protocol === "https:" || (url.protocol === "http:" && LOOPBACK_HOSTS.has(url.hostname)));
  } catch {
    console.warn("Client redirect unreadable");
    return false;
  }
}

export async function buildClientDocument(client: SignedClient, origin: string, key: string): Promise<ClientDocument> {
  const payload = encodeBase64Url(new TextEncoder().encode(JSON.stringify(client)));
  const signature = await sign(payload, key);
  return toDocument(`${origin}${CLIENTS_PATH}${payload}.${signature}`, client);
}

export async function findClientDocument(pathname: string, origin: string, key: string): Promise<ClientDocument | null> {
  const m = DOCUMENT_ID.exec(pathname.slice(CLIENTS_PATH.length));
  if (!pathname.startsWith(CLIENTS_PATH) || !m) return null;
  const [, payload, signature] = m;
  if (!isSameHex(signature, await sign(payload, key))) return null;
  const client = parseSignedClient(decodeBase64Url(payload));
  return client ? toDocument(`${origin}${pathname}`, client) : null;
}

function toDocument(clientId: string, client: SignedClient): ClientDocument {
  return {
    client_id: clientId,
    client_name: client.n,
    redirect_uris: client.r,
    token_endpoint_auth_method: "none",
    grant_types: ["authorization_code", "refresh_token"],
    response_types: ["code"],
  };
}

function parseSignedClient(bytes: Uint8Array | null): SignedClient | null {
  if (!bytes) return null;
  try {
    const value = JSON.parse(new TextDecoder().decode(bytes)) as Record<string, unknown>;
    return typeof value.n === "string" && Array.isArray(value.r) && value.r.every((r) => typeof r === "string") ? { n: value.n, r: value.r } : null;
  } catch {
    console.warn("Signed client document unreadable");
    return null;
  }
}

function sign(payload: string, key: string): Promise<string> {
  return hmacSha256Hex(key, SIGNING_CONTEXT + payload);
}
