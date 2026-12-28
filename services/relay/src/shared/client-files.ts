import type { Env } from "../env.ts";
import { isJsonObject } from "./logic.ts";

export const CLIENT_FILES_NAME = "client-files.json";
const APPROVAL_SCRIPT = "approval.js";

export async function findApprovalScript(env: Pick<Env, "ASSETS">, url: URL): Promise<string | null> {
  const reply = await env.ASSETS.fetch(new URL(`/${CLIENT_FILES_NAME}`, url));
  const files: unknown = reply.ok ? await reply.json() : null;
  const path = isJsonObject(files) ? files[APPROVAL_SCRIPT] : undefined;
  if (typeof path === "string") return path;
  console.warn("The approval page's script is missing from this deploy");
  return null;
}
