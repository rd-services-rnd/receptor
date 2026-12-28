import { test } from "node:test";
import assert from "node:assert/strict";
import type { OwnerDO } from "../support/durable-objects.ts";
import { UNCOUNTED_PER_MINUTE, UncountedRequest } from "../../src/usage/uncounted-requests.ts";
import { OWNER, setWorld, signedIn } from "../support/set-world.ts";

type World = Pick<Awaited<ReturnType<typeof setWorld>>, "env">;

function useUpSignInSteps({ env }: World): void {
  const owner = (env.OWNER as { get: (name: string) => InstanceType<typeof OwnerDO> }).get(OWNER);
  for (let sent = 0; sent < UNCOUNTED_PER_MINUTE[UncountedRequest.SignIn]; sent++) owner.admitUncounted(UncountedRequest.SignIn, Date.now());
}

test("renewing a sign-in over and over is slowed down for a minute, and the same token then works", async (t) => {
  const world = await signedIn();
  const renew = () => world.exchange("", { grant_type: "refresh_token", refresh_token: world.tokens.refresh_token });
  useUpSignInSteps(world);
  const slowed = await renew();
  assert.equal(slowed.status, 429);
  assert.equal(slowed.headers.get("Retry-After"), "60");
  assert.equal((await world.exec("work-phone")).status, 200);
  const later = Date.now() + 61_000;
  t.mock.method(Date, "now", () => later);
  assert.equal((await renew()).status, 200);
});

test("an approval page that checks too often keeps waiting and doesn't reach the phone", async () => {
  const world = await setWorld();
  world.state.isWaiting = true;
  const step = await world.begin();
  assert.equal((await world.check(step)).kind, "waiting");
  const asked = world.frames.length;
  useUpSignInSteps(world);
  assert.equal((await world.check(step)).kind, "waiting");
  assert.equal(world.frames.length, asked);
});
