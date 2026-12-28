import { test } from "node:test";
import assert from "node:assert/strict";
import { buildEnrolStatement, signEnrolStatement } from "../../src/owner/enrol-statement.ts";
import { buildNarrowStatement, NarrowKind, parseNarrowSigningKey } from "../../src/owner/narrow-command.ts";
import { importNarrowTestPublicKey, isLowS, isSignedBy, makeNarrowTestKeys } from "../support/narrow-keys.ts";
import { NARROW_TEST_VECTOR } from "../support/narrow-vector.ts";
import { ENROL_TEST_VECTOR as vector } from "../support/enrol-vector.ts";

const SIGNATURES_TRIED = 24;

test("the enrol statement is the five lines the phone builds, with no trailing newline", () => {
  const statement = buildEnrolStatement(vector.challenge, vector.grant, vector.account);
  assert.equal(new TextDecoder().decode(statement), vector.statement);
  assert.equal(vector.statement.split("\n").length, 5);
});

test("an enrol statement field that spans lines is refused", () => {
  for (const [challenge, grant, account] of [
    ["a\nb", vector.grant, vector.account], [vector.challenge, "user_owner1.cc\ncc", vector.account], [vector.challenge, vector.grant, "owner@example.com\nreceptor"],
  ]) {
    assert.throws(() => buildEnrolStatement(challenge, grant, account), /one line each/);
  }
});

test("the shared test vector: the enrol statement, and a WebCrypto signature the phone verifies", async () => {
  const publicKey = await importNarrowTestPublicKey(NARROW_TEST_VECTOR.publicKeyText);
  assert.equal(await isSignedBy(publicKey, vector.signature, new TextEncoder().encode(vector.statement)), true);
  assert.equal(isLowS(vector.signature), true);
  const signing = await parseNarrowSigningKey({ RELAY_NARROW_KEY: NARROW_TEST_VECTOR.privateKeyText });
  assert.equal(signing.kind, "key");
  if (signing.kind !== "key") return;
  const fresh = await signEnrolStatement(signing.key, vector.challenge, vector.grant, vector.account);
  assert.equal(await isSignedBy(publicKey, fresh, new TextEncoder().encode(vector.statement)), true);
});

test("every enrol signature is 64 bytes, has a low s and verifies only over its own statement", async () => {
  const keys = await makeNarrowTestKeys();
  const signing = await parseNarrowSigningKey({ RELAY_NARROW_KEY: keys.privateKeyText });
  assert.equal(signing.kind, "key");
  if (signing.kind !== "key") return;
  const statement = buildEnrolStatement(vector.challenge, vector.grant, vector.account);
  const other = buildEnrolStatement(vector.challenge, vector.grant, "other@example.com");
  for (let i = 0; i < SIGNATURES_TRIED; i++) {
    const signature = await signEnrolStatement(signing.key, vector.challenge, vector.grant, vector.account);
    assert.equal(Buffer.from(signature, "base64url").length, 64);
    assert.match(signature, /^[A-Za-z0-9_-]+$/);
    assert.equal(isLowS(signature), true);
    assert.equal(await isSignedBy(keys.publicKey, signature, statement), true);
    assert.equal(await isSignedBy(keys.publicKey, signature, other), false);
  }
});

test("an enrol signature never verifies as a narrow command, and a narrow signature never as an enrolment", async () => {
  const keys = await makeNarrowTestKeys();
  const signing = await parseNarrowSigningKey({ RELAY_NARROW_KEY: keys.privateKeyText });
  assert.equal(signing.kind, "key");
  if (signing.kind !== "key") return;
  const enrol = await signEnrolStatement(signing.key, vector.challenge, vector.grant, vector.account);
  const narrow = buildNarrowStatement("0123456789ab", 1, { kind: NarrowKind.Pause });
  assert.equal(await isSignedBy(keys.publicKey, enrol, narrow), false);
  assert.equal(await isSignedBy(keys.publicKey, NARROW_TEST_VECTOR.signature, buildEnrolStatement(vector.challenge, vector.grant, vector.account)), false);
});
