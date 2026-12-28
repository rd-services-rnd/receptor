import { readFileSync } from "node:fs";
import { test } from "node:test";
import assert from "node:assert/strict";
import { buildAgentNames, findActorName, toActorName } from "../../client/src/activity/agent-refs.ts";
import { listEntryAgents, listShownEntries } from "../../client/src/activity/entry-filter.ts";
import { findDetailText, isActionNamed, isOutcomeNamed, isOutcomeShown, readEntry, toActionText, toOutcomeSentence, toOutcomeText } from "../../client/src/activity/entry-text.ts";
import { ACTIVITY_TABS, EXIT_DENIED } from "../../src/activity/activity-tabs.ts";
import { AGENTS, buildConnection, CONNECTIONS, NOW_MS } from "../browser/support/owner-api-fixtures.ts";
import { PHONE_PAUSE_PLACES } from "../support/phone-pause-places.ts";

const UTC = { timeZone: "UTC" };
const NAMES = buildAgentNames({ agents: AGENTS }, CONNECTIONS, NOW_MS, UTC);

function entry(action: string, detail: string | object = "", outcome = "ok", connection = "owner", seq = 1) {
  return readEntry({ seq, ts: NOW_MS, action, connection, detail: typeof detail === "string" ? detail : JSON.stringify(detail), outcome });
}

const detailOf = (...parts: Parameters<typeof entry>) => findDetailText(entry(...parts), NAMES);
const actionOf = (...parts: Parameters<typeof entry>) => toActionText(entry(...parts));

test("an entry is titled by what the phone says was done, by what was tried, or by the action's own label", () => {
  assert.equal(actionOf("cmd", { line: "receptor screen dump", done: "Read the screen in Messages" }, "exit 0"), "Read the screen in Messages");
  assert.equal(actionOf("cmd", { line: "receptor contacts find x", verb: "find contacts", reason: "ability-off" }, `exit ${EXIT_DENIED}`), "Couldn't find contacts");
  assert.equal(actionOf("cmd", { line: "receptor status", done: "  " }, "exit 0"), "Ran a command");
  assert.equal(actionOf("runtime.exec", "ls", "refused: paused"), "Tried to run code");
  assert.equal(actionOf("sms.send", "hello", "no confirmation"), "Tried to send a text");
  assert.equal(actionOf("sms.send", "hello", "sent"), "Sent a text");
  assert.equal(actionOf("new.unknown"), "Other activity");
  assert.equal(actionOf("constructor"), "Other activity");
  assert.equal(actionOf("remote.revoke", "zzzzzz", "no such connection"), "Tried to disconnect an agent from the dashboard");
  assert.deepEqual([actionOf("remote.disconnect_all"), actionOf("disconnect.all")], ["Disconnected every agent from the dashboard", "Disconnected every agent"]);
});

test("each result of an owner's act is named by what happened, never by what was asked for", () => {
  assert.deepEqual(["approved", "declined", "no answer", "paused"].map((outcome) => actionOf("app.allow", "Maps for Claude", outcome)), ["Allowed an app", "Didn't allow an app", "Didn't answer about an app", "Didn't allow an app"]);
  const missed = entry("remote.pause_agent", "zzzzzz", "no such connection");
  assert.deepEqual([toActionText(missed), toOutcomeText(missed)], ["Tried to pause an agent from the dashboard", "Agent not found"]);
  const unconfirmed = entry("sms.send", "hello", "no confirmation");
  assert.deepEqual([toActionText(unconfirmed), toOutcomeText(unconfirmed)], ["Tried to send a text", "No confirmation"]);
  assert.deepEqual(["web_address.set", "web_address.removed", "access_key.created"].map((action) => actionOf(action)), ["Set the address", "Removed the address", "Created an access key"]);
});

test("each outcome of running code has owner words, and only one nobody knows keeps its recorded words", () => {
  const outcomes: [string, string, string, boolean][] = [
    ["started", "Started", "Started", true], ["exit 0", "Done", "Done", true], ["job j7k2", "Started in the background", "Started in the background", true], ["ended", "Ended", "Ended", true],
    ["refused: sandbox-full", "Refused", "Refused because this agent's sandbox is full.", true], ["refused: something-new", "Refused", "Refused", false],
    ["exit 2", "Failed", "Failed", false], ["still going", "Other result", "Other result", false],
  ];
  for (const [outcome, word, sentence, isNamed] of outcomes) {
    const read = entry("runtime.exec", "python3 a.py", outcome, "k3f9q2");
    assert.deepEqual([toOutcomeText(read), toOutcomeSentence(read), isOutcomeNamed(read)], [word, sentence, isNamed], outcome);
  }
});

test("a receptor command's outcome says what happened, never what the agent should do next", () => {
  assert.deepEqual(["exit 75", "exit 2", `exit ${EXIT_DENIED}`].map((outcome) => toOutcomeText(entry("cmd", { line: "receptor sms send" }, outcome))), ["Didn't finish", "Wrong command", "Refused"]);
});

test("an outcome the action already says is left out, and a refusal never is", () => {
  assert.deepEqual([isOutcomeShown(entry("sms.send", "x", "sent")), isOutcomeShown(entry("sms.send", "x", "no confirmation")), isOutcomeShown(entry("settings.wake_and_ask", "on", ""))], [false, true, false]);
});

test("the phone's reason shows only for a refused command, never advice meant for the agent", () => {
  const fields = { line: "receptor location get", verb: "check the location", msg: "location is turned off in Abilities" };
  assert.equal(detailOf("cmd", { ...fields, reason: "ability-off" }, "exit 77"), "Location is turned off in Abilities");
  assert.equal(detailOf("cmd", { ...fields, reason: "not-found", msg: "no fix in the last 10 minutes" }, "exit 1"), "No fix in the last 10 minutes");
  assert.equal(detailOf("cmd", { ...fields, msg: "use --limit" }, "exit 2"), null);
  assert.equal(entry("cmd", { ...fields, msg: "use --limit" }, "exit 2").parts.line, "receptor location get");
});

test("a sent text keeps who it went to apart from its message", () => {
  const read = entry("sms.send", "to Harbour Cycles +61400000000: Is the bike ready? Pick-up: 5pm", "sent");
  assert.equal(findDetailText(read, NAMES), "To Harbour Cycles");
  assert.deepEqual(read.parts.facts, [{ term: "To", value: "Harbour Cycles +61400000000" }, { term: "Message", value: "Is the bike ready? Pick-up: 5pm" }]);
  assert.equal(detailOf("sms.send", "hello", "sent"), "hello");
});

test("a pause says where it came from, unless its action already does", () => {
  assert.deepEqual(PHONE_PAUSE_PLACES.others.map((place) => detailOf("access.pause", place)), ["From Quick Settings", "From a request", "From the notification"]);
  assert.deepEqual([detailOf("access.pause", PHONE_PAUSE_PLACES.here), detailOf("remote.pause", PHONE_PAUSE_PLACES.dashboard), detailOf("access.pause")], [null, null, null]);
});

test("a sandbox delete names only the agent, and a risky ability only the ability", () => {
  const [slot] = Object.keys((JSON.parse(readFileSync(new URL("../../../../protocol/sandboxes.json", import.meta.url), "utf8")) as { slots: object }).slots);
  assert.equal(detailOf("sandbox.delete", `Work: Claude: ${slot}`), "Work: Claude");
  assert.equal(detailOf("risk.on", "Fill password fields (kept on)"), "Fill password fields");
  assert.equal(detailOf("risk.used", "Pass codes on: text to +447700900123"), "Pass codes on");
});

test("an app is named without its package, and an agent without its reference", () => {
  assert.equal(detailOf("app.allow", "Messages (com.example.messages) for Claude"), "Messages for Claude");
  assert.equal(detailOf("remote.pause_agent", "k3f9q2", "no such connection"), "Claude (3f9a2b)");
  assert.equal(detailOf("remote.pause_agent", "zzzzzz", "no such connection"), null);
});

test("an agent is called by the same name as everywhere else, and one nobody knows is told apart by its reference", () => {
  assert.deepEqual(["owner", "system", "runtime", "k3f9q2", "z9y8x7", "g5h4j3"].map((actor) => toActorName(actor, NAMES)), ["You", "Receptor", "Receptor", "Claude (3f9a2b)", "Claude (81c4d0)", "Another agent (g5h4j3)"]);
});

test("an agent only the phone knows can't pass for the owner or Receptor", () => {
  const connections = [buildConnection({ ref: "aaaaaa", agentId: null, name: "You" }), buildConnection({ ref: "bbbbbb", agentId: null, name: "Receptor" })];
  assert.deepEqual([...buildAgentNames({ agents: [] }, connections, NOW_MS, UTC).values()], ["You (aaaaaa)", "Receptor (bbbbbb)"]);
});

test("same-named agents only the phone knows are told apart by when they signed in", () => {
  const day = 86_400_000;
  const connections = [buildConnection({ ref: "aaaaaa", agentId: null, name: "Codex", signedInMs: NOW_MS - 8 * day }), buildConnection({ ref: "bbbbbb", agentId: null, name: "Codex", signedInMs: NOW_MS - 5 * day })];
  const names = buildAgentNames({ agents: [] }, connections, NOW_MS, UTC);
  assert.deepEqual([...names.values()], ["Codex (signed in 14 Dec)", "Codex (signed in 17 Dec)"]);
});

test("each tab shows only the entries its rule names, and the find box and agent choice narrow them further", () => {
  const entries = [
    entry("runtime.exec", "ls", "refused: paused", "k3f9q2", 5), entry("confirm", "Open Example Bank?", "declined", "k3f9q2", 4), entry("sms.send", "to Sam +61400000000: Running late", "sent", "a71mx0", 3),
    entry("mode.set", "Claude Code: Trusted", "ok", "owner", 2), entry("cmd", { done: "Read 4 notifications", line: "receptor notif list" }, "exit 0", "k3f9q2", 1),
  ];
  const show = (tab: string, actor: string | null = null, query = "") =>
    listShownEntries(entries, { rule: ACTIVITY_TABS.find(({ key }) => key === tab)!.rule, actor, query }, NAMES).map(({ seq }) => seq);
  assert.deepEqual({ all: show("all"), refused: show("refused"), asked: show("asked"), sent: show("sent"), settings: show("settings") }, { all: [5, 4, 3, 2, 1], refused: [5], asked: [4], sent: [3], settings: [2] });
  assert.deepEqual([show("all", "a71mx0"), show("all", null, "RUNNING late"), show("all", null, "sms.send"), show("all", null, "notif list"), show("all", "k3f9q2", "bank"), show("all", null, "none")], [[3], [3], [3], [1], [4], []]);
  assert.deepEqual(listEntryAgents(entries), ["k3f9q2", "a71mx0"]);
});

test("the Refused tab's exit code is the protocol's denied exit code, and blocked sites belong to their tabs", () => {
  const exits = JSON.parse(readFileSync(new URL("../../../../protocol/exit-codes.json", import.meta.url), "utf8")) as Record<string, number>;
  assert.equal(EXIT_DENIED, exits.DENIED);
  const actionsOf = (key: string) => {
    const { rule } = ACTIVITY_TABS.find((tab) => tab.key === key)!;
    return rule.kind === "match" ? rule.actions : [];
  };
  assert.ok(actionsOf("refused").includes("net.blocked"));
  for (const action of ["site.allow", "site.remove", "site.block", "site.unblock"]) assert.ok(actionsOf("settings").includes(action), action);
});

test("an action without a label of its own keeps its recorded name for the pane", () => {
  assert.deepEqual([isActionNamed(entry("sms.send")), isActionNamed(entry("hosted.future"))], [true, false]);
});

test("details with hidden characters or broken records stay plain text", () => {
  assert.equal(detailOf("mode.set", "Claude \u202Eevil"), "Claude [U+202E]evil");
  assert.equal(detailOf("mode.set", "{not json"), "{not json");
});

test("an entry the phone keeps private shows its action and time, and says where the details are", () => {
  const hidden = readEntry({ seq: 4, ts: NOW_MS, action: "sms.send", connection: null, detail: null, outcome: null });
  assert.equal(findDetailText(hidden, NAMES), "Details stay on the phone");
  assert.equal(findActorName(hidden, NAMES), null);
  assert.equal(isOutcomeShown(hidden), false);
  assert.deepEqual(listEntryAgents([hidden]), []);
});
