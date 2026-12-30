import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";

function contract(name: string) {
  return JSON.parse(readFileSync(new URL(`../../../../protocol/${name}.json`, import.meta.url), "utf8"));
}

test("the relay adds one required free-text handle to each phone tool", () => {
  const phone = contract("mcp-tools").tools;
  const relay = contract("relay-mcp-tools").tools;
  assert.deepEqual(relay.map(({ name }) => name), ["exec", "view"]);
  for (const [index, tool] of relay.entries()) {
    const { properties, required, ...shape } = phone[index].inputSchema;
    assert.deepEqual(tool.inputSchema, {
      ...shape, properties: { ...properties, device: { type: "string" } }, required: ["device", ...required],
    });
    assert.deepEqual(tool.annotations, phone[index].annotations);
  }
});

test("only the relay lists devices, and each reason a phone didn't answer has the pinned exit code", async () => {
  const { UNANSWERED_EXITS } = await import("../../src/sets/set-devices.ts");
  const commands = contract("commands").commands.filter(({ runsIn }) => runsIn === "relay");
  assert.deepEqual(commands, [{ name: "devices", tier: "METADATA", asks: false, platforms: ["relay"], runsIn: "relay", flags: { json: false } }]);
  const exits = contract("exit-codes");
  const { failures } = contract("device-sets");
  assert.deepEqual(Object.keys(failures), ["device-offline", "device-signed-out", "wake_timeout", "outcome_unknown", "over_limit"]);
  for (const [reason, exit] of Object.entries({ ...UNANSWERED_EXITS, over_limit: 69 })) assert.equal(exits[failures[reason]], exit, reason);
});

test("approval delivery uses the pinned request, time limits and refusal names", async () => {
  const { APPROVAL_HEADER, REFUSAL_HEADER, APPROVAL_REASONS, RECEIPT_TIMEOUT_MS, APPROVAL_TIMEOUT_MS } = await import("../../src/approval/approval-reason.ts");
  const { ApprovalStatus } = await import("../../src/approval/phone-reply.ts");
  const { JSON_TYPE } = await import("../../src/shared/json-reply.ts");
  const { SET_VERSION } = await import("../../src/sets/set-phone.ts");
  assert.deepEqual(contract("device-sets").approval, {
    header: APPROVAL_HEADER, refusalHeader: REFUSAL_HEADER, version: SET_VERSION, fields: ["id", "name", "ttlMs", "connectionRef"],
    receipt: "200 /authorize/wait?id=", receiptTimeoutMs: RECEIPT_TIMEOUT_MS,
    approvalTimeoutMs: APPROVAL_TIMEOUT_MS, reasons: APPROVAL_REASONS,
    json: {
      accept: JSON_TYPE, statusField: "status", statuses: Object.values(ApprovalStatus),
      fields: { waiting: ["id"], answered: ["location"], refused: [] },
      optionalFields: { waiting: ["matchNumber"], refused: ["reason"] },
    },
  });
});
