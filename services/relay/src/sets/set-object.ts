import type { Env } from "../env.ts";

export function setObject(env: Env, id: string) {
  return env.AGENT_SET.get(env.AGENT_SET.idFromName(id));
}
