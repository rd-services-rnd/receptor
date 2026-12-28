import { test } from "node:test";
import assert from "node:assert/strict";
import { createPrivateKey } from "node:crypto";
import {
  buildNarrowStatement, NarrowKind, parseNarrowSigningKey, signNarrowCommand, toLowS, toNextNarrowSeq,
} from "../../src/owner/narrow-command.ts";
import { encodeBase64Url } from "../../src/shared/logic.ts";
import { importNarrowTestPublicKey, isLowS, isSignedBy, makeNarrowTestKeys, toHighS } from "../support/narrow-keys.ts";
import { NARROW_TEST_VECTOR as vector } from "../support/narrow-vector.ts";

const phoneId = "0123456789ab";

test("the signed statement is the same text the phone builds, one field per line", () => {
  const text = (bytes: Uint8Array) => new TextDecoder().decode(bytes);
  assert.equal(text(buildNarrowStatement(phoneId, 42, { kind: NarrowKind.Revoke, ref: "abcd2345" })), "receptor-relay-v1\nnarrow\n0123456789ab\n42\nrevoke\nabcd2345");
  assert.equal(text(buildNarrowStatement(phoneId, 7, { kind: NarrowKind.Pause })), "receptor-relay-v1\nnarrow\n0123456789ab\n7\npause\n");
  assert.equal(text(buildNarrowStatement(phoneId, 8, { kind: NarrowKind.DisconnectAll })), "receptor-relay-v1\nnarrow\n0123456789ab\n8\ndisconnect_all\n");
  for (const [id, seq] of [["0123456789AB", 1], ["phone", 1], [phoneId, 0], [phoneId, 1.5], [phoneId, Number.MAX_SAFE_INTEGER + 1]] as const) {
    assert.throws(() => buildNarrowStatement(id, seq, { kind: NarrowKind.Pause }), `${id} ${seq}`);
  }
});

test("the relay can sign only commands that pause or disconnect, and nothing that widens", () => {
  assert.deepEqual(Object.values(NarrowKind).sort(), ["disconnect_all", "pause", "pause_agent", "revoke", "sign_out"]);
});

test("each sequence for a phone is above the last, even when the clock stands still or steps back", () => {
  const seq = (value: number) => ({ kind: "seq", seq: value });
  assert.deepEqual(toNextNarrowSeq(undefined, 1_000), seq(1_000));
  assert.deepEqual(toNextNarrowSeq(1_000, 1_000), seq(1_001));
  assert.deepEqual(toNextNarrowSeq(5_000, 1_000), seq(5_001));
  assert.deepEqual(toNextNarrowSeq(999, 1_000.7), seq(1_000));
  for (const stored of ["5000", -4, 1.5, null, {}]) assert.deepEqual(toNextNarrowSeq(stored, 1_000), seq(1_000), String(stored));
});

test("a sequence that would pass the largest safe integer is never issued", () => {
  assert.deepEqual(toNextNarrowSeq(Number.MAX_SAFE_INTEGER - 1, 1_000), { kind: "seq", seq: Number.MAX_SAFE_INTEGER });
  assert.deepEqual(toNextNarrowSeq(Number.MAX_SAFE_INTEGER, 1_000), { kind: "exhausted" });
  assert.deepEqual(toNextNarrowSeq(undefined, Number.MAX_SAFE_INTEGER + 2), { kind: "exhausted" });
  assert.deepEqual(toNextNarrowSeq(undefined, Number.NaN), { kind: "exhausted" });
});

async function exportPkcs8Text(algorithm: EcKeyGenParams | { name: string }): Promise<string> {
  const pair = await crypto.subtle.generateKey(algorithm, true, ["sign", "verify"]) as CryptoKeyPair;
  return Buffer.from(await crypto.subtle.exportKey("pkcs8", pair.privateKey)).toString("base64");
}

test("the signing key is read only from the secret as a P-256 PKCS #8 key, and a missing or unreadable one is told apart", async () => {
  const keys = await makeNarrowTestKeys();
  assert.deepEqual(await parseNarrowSigningKey({}), { kind: "unset" });
  assert.deepEqual(await parseNarrowSigningKey({ RELAY_NARROW_KEY: "" }), { kind: "unset" });
  const p384 = await exportPkcs8Text({ name: "ECDSA", namedCurve: "P-384" });
  const ed25519 = await exportPkcs8Text({ name: "Ed25519" });
  const sec1 = createPrivateKey({ key: Buffer.from(keys.privateKeyText, "base64"), format: "der", type: "pkcs8" }).export({ format: "der", type: "sec1" }).toString("base64");
  const garbage = `${keys.privateKeyText.slice(0, 48)}${"A".repeat(136)}`;
  const unreadable = ["x", keys.privateKeyText.slice(1), `${keys.privateKeyText}\n`, keys.privateKeyText.slice(0, -4), "A".repeat(184), p384, ed25519, sec1, garbage];
  const warn = console.warn;
  const warnings: unknown[] = [];
  console.warn = (message: unknown) => { warnings.push(message); };
  try {
    for (const text of unreadable) {
      assert.deepEqual(await parseNarrowSigningKey({ RELAY_NARROW_KEY: text }), { kind: "unreadable" }, text.length.toString());
    }
  } finally { console.warn = warn; }
  assert.deepEqual(warnings, Array(unreadable.length).fill("Narrow signing key unreadable"));
  assert.equal((await parseNarrowSigningKey({ RELAY_NARROW_KEY: keys.privateKeyText })).kind, "key");
});

test("the shared test vector: the phone's statement, and a WebCrypto signature the phone verifies", async () => {
  const command = { kind: NarrowKind.Revoke, ref: vector.ref } as const;
  const statement = buildNarrowStatement(vector.phoneId, vector.seq, command);
  assert.equal(new TextDecoder().decode(statement), vector.statement);
  const publicKey = await importNarrowTestPublicKey(vector.publicKeyText);
  assert.equal(await isSignedBy(publicKey, vector.signature, statement), true);
  assert.equal(isLowS(vector.signature), true);
  const signing = await parseNarrowSigningKey({ RELAY_NARROW_KEY: vector.privateKeyText });
  assert.equal(signing.kind, "key");
  if (signing.kind !== "key") return;
  const body = await signNarrowCommand(signing.key, vector.phoneId, vector.seq, command);
  assert.equal(await isSignedBy(publicKey, body.signature, statement), true);
});

test("every signature the relay sends is r and s in 64 bytes with the low s, and still verifies", async () => {
  const keys = await makeNarrowTestKeys();
  const signing = await parseNarrowSigningKey({ RELAY_NARROW_KEY: keys.privateKeyText });
  if (signing.kind !== "key") throw new Error("test key unreadable");
  for (let i = 1; i <= 64; i++) {
    const body = await signNarrowCommand(signing.key, phoneId, i, { kind: NarrowKind.Pause });
    assert.match(body.signature, /^[A-Za-z0-9_-]{85}[AQgw]$/);
    assert.equal(isLowS(body.signature), true, String(i));
    assert.equal(await isSignedBy(keys.publicKey, body.signature, buildNarrowStatement(phoneId, i, { kind: NarrowKind.Pause })), true);
  }
});

test("a high s is turned into its low twin, and a low s is left as it is", () => {
  const raw = (text: string) => new Uint8Array(Buffer.from(text, "base64url"));
  const high = toHighS(vector.signature);
  assert.equal(isLowS(high), false);
  assert.equal(encodeBase64Url(toLowS(raw(high))), vector.signature);
  assert.equal(encodeBase64Url(toLowS(raw(vector.signature))), vector.signature);
  for (const size of [0, 63, 65, 72]) assert.throws(() => toLowS(new Uint8Array(size)), String(size));
});

test("a signed command verifies with the matching public key and with no other", async () => {
  const keys = await makeNarrowTestKeys();
  const other = await makeNarrowTestKeys();
  const signing = await parseNarrowSigningKey({ RELAY_NARROW_KEY: keys.privateKeyText });
  assert.equal(signing.kind, "key");
  if (signing.kind !== "key") return;
  const command = { kind: NarrowKind.Revoke, ref: "abcd2345" } as const;
  const body = await signNarrowCommand(signing.key, phoneId, 42, command);
  assert.deepEqual(Object.keys(body), ["seq", "kind", "ref", "signature"]);
  assert.equal(body.seq, 42);
  assert.equal(body.ref, "abcd2345");
  assert.match(body.signature, /^[A-Za-z0-9_-]{86}$/);
  assert.equal(await isSignedBy(keys.publicKey, body.signature, buildNarrowStatement(phoneId, 42, command)), true);
  assert.equal(await isSignedBy(other.publicKey, body.signature, buildNarrowStatement(phoneId, 42, command)), false);
  assert.equal(await isSignedBy(keys.publicKey, body.signature, buildNarrowStatement(phoneId, 43, command)), false);
  assert.equal(await isSignedBy(keys.publicKey, body.signature, buildNarrowStatement("ba9876543210", 42, command)), false);
});
