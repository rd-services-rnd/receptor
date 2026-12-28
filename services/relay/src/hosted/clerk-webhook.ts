import type { HostedEnv } from "./index.ts";
import { ACCOUNT_ID } from "../owner/owner-session.ts";
import { buildTooLargeReply, readBodyBytes } from "../gateway/forward-input.ts";
import { concatBytes, isJsonObject } from "../shared/logic.ts";

export const CLERK_WEBHOOK = { method: "POST", path: "/v1/clerk/webhook" };
const TOLERANCE_SECONDS = 300;

function decode(value: string) {
  if (!/^[a-zA-Z0-9+/]+={0,2}$/.test(value) || value.length % 4 === 1) return null;
  try {
    return Uint8Array.from(atob(value), ch => ch.charCodeAt(0));
  } catch {
    console.warn("Unreadable webhook encoding");
    return null;
  }
}

async function authentic(headers: Headers, raw: Uint8Array, secret: string) {
  const id = headers.get("svix-id");
  const stamp = headers.get("svix-timestamp");
  if (!id || !/^[A-Za-z0-9_-]+$/.test(id) || !stamp || !/^\d+$/.test(stamp)) return false;
  if (Math.abs(Math.floor(Date.now() / 1000) - Number(stamp)) > TOLERANCE_SECONDS) return false;
  const bytes = decode(secret.replace(/^whsec_/, ""));
  if (!bytes) return false;
  const key = await crypto.subtle.importKey("raw", bytes, { name: "HMAC", hash: "SHA-256" }, false, ["verify"]);
  const prefix = new TextEncoder().encode(id + "." + stamp + ".");
  const message = concatBytes(prefix, raw);
  for (const part of (headers.get("svix-signature") ?? "").split(" ")) {
    if (!part.startsWith("v1,")) continue;
    const signature = decode(part.slice(3));
    if (signature?.length === 32 && await crypto.subtle.verify("HMAC", key, signature, message)) return true;
  }
  return false;
}

function parseEvent(raw: Uint8Array) {
  let input: unknown;
  try {
    input = JSON.parse(new TextDecoder("utf-8", { fatal: true, ignoreBOM: true }).decode(raw));
  } catch {
    console.warn("Unreadable Clerk event");
    return null;
  }
  if (!isJsonObject(input) || !isJsonObject(input.data)) return null;
  const { type, timestamp, data } = input;
  if (typeof timestamp !== "number" || !Number.isSafeInteger(timestamp) || timestamp <= 0) return null;
  if (typeof data.id !== "string" || !ACCOUNT_ID.test(data.id)) return null;
  const account = data.id;
  if (type === "user.deleted") return { account, timestamp, state: "deleted" as const };
  if (type !== "user.updated" || typeof data.banned !== "boolean") return null;
  return { account, timestamp, state: data.banned ? "banned" as const : "active" as const };
}

export async function serveClerkWebhook(req: Request, env: HostedEnv) {
  const secret = env.CLERK_WEBHOOK_SIGNING_SECRET;
  if (!secret) return new Response(null, { status: 503 });
  const raw = await readBodyBytes(req);
  if (!raw) return buildTooLargeReply();
  if (!await authentic(req.headers, raw, secret)) return new Response(null, { status: 401 });
  const event = parseEvent(raw);
  if (!event) return new Response(null, { status: 400 });
  const owner = env.OWNER.get(env.OWNER.idFromName(event.account));
  try {
    await owner.applyClerkChange(event.account, event.state, event.timestamp);
    return new Response(null, { status: 204 });
  } catch {
    console.warn("Clerk account clean-up needs retry");
    return new Response(null, { status: 503 });
  }
}
