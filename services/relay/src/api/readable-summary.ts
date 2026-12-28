import type { Env } from "../env.ts";
import type { SetSummary } from "../sets/set-lifecycle.ts";
import { setObject } from "../sets/set-object.ts";

export async function findReadableSummary(env: Env, id: string, accountId: string): Promise<SetSummary | null> {
  try {
    return await setObject(env, id).findSummary(accountId);
  } catch {
    console.warn("Agent connection left out of the dashboard; it couldn't be read");
    return null;
  }
}
