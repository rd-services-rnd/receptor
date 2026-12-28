import { test } from "node:test";
import assert from "node:assert/strict";
import { ApiPath, PagePath } from "../../src/api/owner-api.ts";
import { GatewaySite, SIGN_OUT_PATH } from "../../src/gateway/gateway-path.ts";
import { AnswerKind, BodyKind, OriginRule, OWNER_ROUTES, type OwnerRoute, SessionNeed } from "../../src/owner/owner-routes.ts";
import { buildWorld, changeClerkState, ownerCookie, untouchable, worker } from "../support/gateway-world.ts";
import { GATEWAY_ORIGIN, signOwnerToken } from "../support/owner-jwt.ts";

const DASHBOARD_HOST = "dashboard.gateway.test";
const SITES: Record<GatewaySite, { origin: string; hosts: object }> = {
  [GatewaySite.Gateway]: { origin: GATEWAY_ORIGIN, hosts: { DASHBOARD_HOST } },
  [GatewaySite.Dashboard]: { origin: `https://${DASHBOARD_HOST}`, hosts: { DASHBOARD_HOST } },
  [GatewaySite.GatewayAndDashboard]: { origin: GATEWAY_ORIGIN, hosts: {} },
};
const TYPES: Record<BodyKind, string | null> = {
  [BodyKind.None]: null,
  [BodyKind.Form]: "application/x-www-form-urlencoded",
  [BodyKind.Json]: "application/json",
};
const PATH_SEGMENT = /\{[a-z]+\}/g;
const METHODS = ["GET", "HEAD", "POST", "PUT", "DELETE"];
const POST_ROUTES = OWNER_ROUTES.filter(({ method }) => method === "POST");
const SESSION_ROUTES = OWNER_ROUTES.filter(({ need }) => need !== SessionNeed.None);

const { env: world } = await buildWorld();
const sealed = { ...world, PHONE: untouchable("PHONE"), OWNER: untouchable("OWNER"), LINK_CODES: untouchable("LINK_CODES") };

interface Asking { env?: object; method?: string; origin?: string | null; type?: string | null; cookie?: string; body?: string }

function toAddress({ path, query }: OwnerRoute): string {
  const filled = path.replaceAll(PATH_SEGMENT, "0123456789ab");
  return query === undefined ? filled : `${filled}?${query}`;
}

function toName(route: OwnerRoute, site: GatewaySite): string {
  return `${route.method} ${toAddress(route)} on ${site}`;
}

function ask(route: OwnerRoute, site: GatewaySite, asking: Asking = {}): Promise<Response> {
  const { origin: siteOrigin, hosts } = SITES[site];
  const { env = sealed, method = route.method, origin = siteOrigin, type = TYPES[route.body], cookie, body = "" } = asking;
  const headers = new Headers();
  if (origin !== null) headers.set("Origin", origin);
  if (type !== null) headers.set("Content-Type", type);
  if (cookie !== undefined) headers.set("Cookie", cookie);
  const bytes = method === "GET" || method === "HEAD" ? undefined : new TextEncoder().encode(body);
  return worker.fetch(new Request(siteOrigin + toAddress(route), { method, headers, body: bytes }), { ...env, ...hosts } as never);
}

async function forEachServed(routes: readonly OwnerRoute[], check: (route: OwnerRoute, site: GatewaySite, name: string) => Promise<void>): Promise<void> {
  assert.ok(routes.length > 0);
  for (const route of routes) for (const site of route.sites) await check(route, site, toName(route, site));
}

async function assertSignInAsked(res: Response, route: OwnerRoute, name: string): Promise<void> {
  if (route.answers === AnswerKind.Json) {
    assert.equal(res.status, 401, name);
    assert.deepEqual(await res.json(), { error: "sign_in_required" }, name);
    return;
  }
  assert.equal(res.status, 302, name);
  const next = route.path === ApiPath.AddAgentPhone ? PagePath.Agents : toAddress(route);
  assert.equal(res.headers.get("Location"), `/signin?next=${encodeURIComponent(next)}`, name);
}

test("every POST route takes only its own site's form or JSON, and only sign-out reads no body", () => {
  for (const route of POST_ROUTES) assert.equal(route.origin, OriginRule.SameOrigin, toAddress(route));
  assert.deepEqual(POST_ROUTES.filter(({ body }) => body === BodyKind.None).map(({ path }) => path), [SIGN_OUT_PATH]);
});

test("no GET route needs an origin or reads a body", () => {
  for (const route of OWNER_ROUTES.filter(({ method }) => method === "GET")) {
    assert.deepEqual([route.origin, route.body], [OriginRule.Any, BodyKind.None], toAddress(route));
  }
});

test("each method and address is declared once", () => {
  const names = OWNER_ROUTES.map((route) => `${route.method} ${toAddress(route)}`);
  assert.deepEqual([...new Set(names)], names);
});

test("a route answers 404 on a site it isn't served on, even to a signed-in owner", async () => {
  let checked = 0;
  for (const route of OWNER_ROUTES) {
    for (const site of Object.values(GatewaySite).filter((each) => !route.sites.includes(each))) {
      const res = await ask(route, site, { cookie: await ownerCookie("user_owner1", { origin: SITES[site].origin }) });
      assert.equal(res.status, 404, toName(route, site));
      checked += 1;
    }
  }
  assert.ok(checked > 0);
});

test("a method an address doesn't take answers 405 and names the ones it does", async () => {
  await forEachServed(OWNER_ROUTES, async (route, site, name) => {
    const allowed = OWNER_ROUTES.filter((other) => toAddress(other) === toAddress(route) && other.sites.includes(site)).map(({ method }) => method as string);
    for (const method of METHODS.filter((each) => !allowed.includes(each))) {
      const res = await ask(route, site, { method });
      assert.equal(res.status, 405, `${method} instead of ${name}`);
      assert.equal(res.headers.get("Allow"), allowed.join(", "), name);
    }
  });
});

test("a POST with a foreign or missing Origin answers 403 before its type or session is looked at", async () => {
  await forEachServed(POST_ROUTES, async (route, site, name) => {
    for (const origin of ["https://evil.example", "null", null, `${SITES[site].origin}.evil.example`, SITES[site].origin.replace("https:", "http:")]) {
      const res = await ask(route, site, { origin, type: "text/plain" });
      assert.equal(res.status, 403, `${name} from ${origin}`);
      if (route.answers === AnswerKind.Json) assert.deepEqual(await res.json(), { error: "wrong_origin" }, name);
    }
  });
});

test("a POST of the wrong type answers 415 before its session is looked at", async () => {
  await forEachServed(POST_ROUTES.filter(({ body }) => body !== BodyKind.None), async (route, site, name) => {
    const other = route.body === BodyKind.Json ? BodyKind.Form : BodyKind.Json;
    for (const type of [TYPES[other], "text/plain", "multipart/form-data"]) assert.equal((await ask(route, site, { type })).status, 415, `${name} as ${type}`);
    const untyped = await worker.fetch(new Request(SITES[site].origin + toAddress(route), {
      method: "POST", headers: { Origin: SITES[site].origin }, body: new Uint8Array([1]),
    }), { ...sealed, ...SITES[site].hosts } as never);
    assert.equal(untyped.status, 415, `${name} with no type`);
  });
});

test("a route that needs a session asks for one, and Clerk's own cookie isn't one", async () => {
  await forEachServed(SESSION_ROUTES, async (route, site, name) => {
    const clerkCookie = `__session=${await signOwnerToken("user_owner1", { claims: { azp: SITES[site].origin } })}`;
    for (const cookie of [undefined, clerkCookie]) await assertSignInAsked(await ask(route, site, { cookie }), route, name);
  });
});

test("a route that needs a session refuses an account that is blocked", async () => {
  const { env } = await buildWorld();
  await changeClerkState(env, "user_owner1", "banned", 1);
  await forEachServed(SESSION_ROUTES, async (route, site, name) => {
    const cookie = await ownerCookie("user_owner1", { origin: SITES[site].origin });
    await assertSignInAsked(await ask(route, site, { env, cookie }), route, name);
  });
});

test("a signed-in owner's JSON that can't be read answers 400", async () => {
  await forEachServed(OWNER_ROUTES.filter(({ body }) => body === BodyKind.Json), async (route, site, name) => {
    const cookie = await ownerCookie("user_owner1", { origin: SITES[site].origin });
    for (const body of ["", "not json", "[]", "{}"]) {
      const res = await ask(route, site, { env: world, cookie, body });
      assert.equal(res.status, 400, name);
      assert.deepEqual(await res.json(), { error: "unreadable_request" }, name);
    }
  });
});
