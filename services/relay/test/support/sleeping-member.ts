import type { TestContext } from "node:test";
import { namespace } from "./gateway-world.ts";
import { ids, signedIn } from "./set-world.ts";
import { setupWakeWorld } from "./wake-world.ts";

export async function sleepingMember(t: TestContext, expires = 900, hasIosToken = true) {
  const world = await signedIn(2, expires);
  const { env } = world;
  const phones = env.PHONE;
  const wake = await setupWakeWorld({ phoneId: ids[1], sets: env, hasIosToken });
  t.after(wake.restore);
  env.PHONE = namespace(id => id === ids[1] ? wake.phoneObj : phones.get(phones.idFromName(id))) as typeof phones;
  return { ...world, ...wake };
}
