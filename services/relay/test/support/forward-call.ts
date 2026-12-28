import { hmacSha256Hex } from "../../src/shared/logic.ts";
import { forwardToOwnedPhone, saveRelayRefusal } from "../../src/gateway/gateway-forward.ts";

export async function buildUnscopedTag(id: string, key: string) {
  return (await hmacSha256Hex(key, id)).slice(0, 32);
}

export async function forwardCall(env: unknown, id: string, origin: string, body = "{}") {
  const reply = await forwardToOwnedPhone(env as never, id, "user_owner1", "POST", new URL("/mcp", origin), {}, body);
  await saveRelayRefusal(env as never, id, reply);
  if (reply.kind !== "reply") throw Error("Unexpected unlink");
  return reply.res;
}
