import { signedIn, ids, OWNER } from "./set-world.ts";
import { worker } from "./gateway-world.ts";

export const PHONE_SECRET = "a".repeat(64);
export const ADDED_AT_MS = 1_800_000_000_000;

export type World = Awaited<ReturnType<typeof phoneAgentsWorld>>;

export async function phoneAgentsWorld(phones = ids, approved = 2) {
  const world = await signedIn(approved, 900, phones);
  const me = { accountId: OWNER as string | null, addedAtMs: ADDED_AT_MS, platform: "ios" as const };
  const { PHONE } = world.env;
  world.env.PHONE = {
    ...PHONE,
    get: (id: string) => Object.assign(PHONE.get(id), { findEnrolled: (secret: string) => secret === PHONE_SECRET ? me : null }),
  };
  return Object.assign(world, { me });
}

export function listPhoneAgents({ env }: { env: World["env"] }, id = ids[2], secret = PHONE_SECRET, relay = worker): Promise<Response> {
  return relay.fetch(new Request("https://api.example.test/v1/phone/agents", { headers: { Authorization: `Bearer ${id}.${secret}` } }), env);
}
