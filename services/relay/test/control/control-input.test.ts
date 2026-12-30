import { test } from "node:test";
import assert from "node:assert/strict";
import { parseControlInput, parseControlRoute } from "../../src/control/control-input.ts";

function input(path: string, method: string, authorization: string | null, body: unknown, isGatewayConfigured = true): unknown {
  return parseControlInput(parseControlRoute(path, method), path, authorization, body, { isGatewayConfigured });
}

const BAD_ENROLMENT = { kind: "refused", status: 400, body: { error: "bad_enrolment" } };
const NOT_FOUND = { kind: "refused", status: 404, body: "Not found" };
const BAD_ADDITION = { kind: "refused", status: 400, body: { error: "bad_addition" } };
const SIGN_IN_AGAIN = { kind: "refused", status: 403, body: { error: "sign_in_again" } };
const grant = `user_owner1.${"c".repeat(64)}`;
const verifier = "v".repeat(43);
const bearer = `Bearer 0123456789ab.${"a".repeat(64)}`;

function expectedInput(path: string, method: string, authorization: string | null) {
  if (path === "/") return { kind: "home" };
  if (path === "/v1/enrol" && method === "POST") return BAD_ENROLMENT;
  if (path !== "/v1/phone") return NOT_FOUND;
  if (authorization !== bearer) return { kind: "refused", status: 401, body: "Unknown phone" };
  if (method === "DELETE") return { kind: "phone-delete", bearer: { id: "0123456789ab", secret: "a".repeat(64) } };
  return { kind: "phone", id: "0123456789ab" };
}

test("control routes preserve method matching and credential decisions", () => {
  let cases = 0;
  const bodies = [null, true, 7, "code", [], {}, { code: "test-code" }, { code: "" }, { code: 7 }, { code: null }, { code: ["test-code"] }];
  const authorizations = [null, "Bearer test-code", "bearer test-code", "Bearer undefined", bearer];
  for (const path of ["/", "/v1/enrol", "/v1/enrol/", "/v1/phone", "/v1/other", "/missing"]) {
    for (const method of ["GET", "POST", "HEAD", "DELETE", "post"]) {
      for (const authorization of authorizations) for (const body of bodies) {
        const expected = expectedInput(path, method, authorization);
        assert.deepEqual(input(path, method, authorization, body), expected, JSON.stringify({ path, method, authorization, body }));
        cases++;
      }
    }
  }
  assert.equal(cases, 1650);
});

test("with the gateway configured, an enrolment that isn't a gateway enrolment is refused with one 400, whatever the bearer", () => {
  const bodies = [null, true, 7, [], "test-code", {}, { code: "test-code" }, { code: "" }, { code: 7 }, { code: ["test-code"] }, { code: "wrong" },
    { grant, verifier }, { code: "c", grant, verifier }];
  for (const body of bodies) for (const authorization of [null, "Bearer test-code"]) {
    assert.deepEqual(input("/v1/enrol", "POST", authorization, body, true), BAD_ENROLMENT, JSON.stringify(body));
  }
});

test("a gateway enrolment with no readable grant is told to sign in again, so the app shows its sign-in", () => {
  for (const body of [{ kind: "gateway" }, { kind: "gateway", code: "c" }, { kind: "gateway", code: "", grant }]) {
    assert.deepEqual(input("/v1/enrol", "POST", null, body, true), SIGN_IN_AGAIN, JSON.stringify(body));
  }
});

test("with the gateway not configured, every enrolment is Not found, whatever its body", () => {
  for (const body of [null, {}, { code: "c" }, { kind: "gateway" }, { kind: "gateway", grant, verifier }]) {
    assert.deepEqual(input("/v1/enrol", "POST", null, body, false), NOT_FOUND, JSON.stringify(body));
  }
});

test("an enrolment kind other than gateway is refused with the same 400, even with a readable grant", () => {
  for (const kind of ["other", "", "GATEWAY", 7, null, ["gateway"], { gateway: true }]) {
    assert.deepEqual(input("/v1/enrol", "POST", null, { kind, grant, verifier }, true), BAD_ENROLMENT, JSON.stringify(kind));
  }
});

test("a gateway phone enrols only with a sign-in grant and verifier, and only when the gateway is configured", () => {
  assert.deepEqual(input("/v1/enrol", "POST", null, { kind: "gateway", grant, verifier }, true),
    { kind: "enrol-gateway", grant: { accountId: "user_owner1", secret: "c".repeat(64), verifier, joinsAgents: false } });
  for (const joinsAgents of [true, false, "true", 1, null]) {
    const parsed = input("/v1/enrol", "POST", null, { kind: "gateway", grant, verifier, joinsAgents }, true);
    assert.equal(parsed.kind === "enrol-gateway" && parsed.grant.joinsAgents, joinsAgents === true);
  }
});

test("an unreadable sign-in grant or verifier is refused before anything is looked up", () => {
  const bad: unknown[] = [
    { kind: "gateway", grant },
    { kind: "gateway", verifier },
    { kind: "gateway", grant: 7, verifier },
    { kind: "gateway", grant, verifier: "short" },
    { kind: "gateway", grant, verifier: "v".repeat(129) },
    { kind: "gateway", grant, verifier: `${"v".repeat(42)}/` },
    { kind: "gateway", grant: `user_owner1.${"c".repeat(63)}`, verifier },
    { kind: "gateway", grant: `user_owner1.${"C".repeat(64)}`, verifier },
    { kind: "gateway", grant: `user.owner1.${"c".repeat(64)}`, verifier },
    { kind: "gateway", grant: `.${"c".repeat(64)}`, verifier },
    { kind: "gateway", grant: "c".repeat(64), verifier },
  ];
  for (const body of bad) assert.deepEqual(input("/v1/enrol", "POST", null, body, true), SIGN_IN_AGAIN, JSON.stringify(body));
});

test("delete needs the phone's bearer and carries it parsed, and rotate is not a route", () => {
  const parsed = { id: "0123456789ab", secret: "a".repeat(64) };
  assert.deepEqual(input("/v1/phone", "DELETE", bearer, null), { kind: "phone-delete", bearer: parsed });
  for (const authorization of [null, "Bearer c", `Bearer 0123456789ab.${"a".repeat(63)}`]) {
    assert.deepEqual(input("/v1/phone", "DELETE", authorization, null), { kind: "refused", status: 401, body: "Unknown phone" });
  }
  for (const method of ["POST", "GET"]) assert.deepEqual(input("/v1/phone/rotate", method, bearer, null), NOT_FOUND);
});

test("an addition needs the phone's bearer, one connection and a readable body", () => {
  const parsed = { id: "0123456789ab", secret: "a".repeat(64) };
  const path = "/v1/phone/agents/abc/addition";
  const answer = { ticket: "t", location: "l" };
  assert.deepEqual(input(path, "POST", bearer, {}), { kind: "phone-addition", bearer: parsed, agentId: "abc", device: null });
  assert.deepEqual(input(path, "POST", bearer, { replaces: "iphone" }), { kind: "phone-addition", bearer: parsed, agentId: "abc", device: "iphone" });
  assert.deepEqual(input(path + "/finish", "POST", bearer, answer), { kind: "phone-addition-finish", bearer: parsed, agentId: "abc", answer });
  for (const body of [null, [], "text", { replaces: 7 }]) assert.deepEqual(input(path, "POST", bearer, body), BAD_ADDITION);
  for (const body of [null, {}, { ticket: "t" }, { ...answer, location: 7 }]) assert.deepEqual(input(path + "/finish", "POST", bearer, body), BAD_ADDITION);
  assert.deepEqual(input(path, "POST", null, {}), { kind: "refused", status: 401, body: "Unknown phone" });
  for (const other of ["/v1/phone/agents//addition", "/v1/phone/agents/a/b/addition", path + "/", path + "/finish/"]) assert.deepEqual(input(other, "POST", bearer, {}), NOT_FOUND);
  for (const method of ["GET", "PUT", "DELETE"]) assert.deepEqual(input(path, method, bearer, {}), NOT_FOUND);
});

test("the parser recognises a valid link-code bearer even without a gateway", () => {
  assert.deepEqual(input("/v1/phone/link-code", "POST", bearer, null, false), {
    kind: "phone-link-code", bearer: { id: "0123456789ab", secret: "a".repeat(64) },
  });
});
