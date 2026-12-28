import { test } from "node:test";
import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import {
  AGENT_AND_SANDBOX_DETAIL_ACTIONS, COMMAND_ACTION, COMMAND_REFUSAL_FIELD, DETAIL_PART_SEPARATOR, MISSING_AGENT_REF_DETAIL_ACTIONS, NAME_AND_REF_DETAIL_ACTIONS, PACKAGE_NAME_PATTERN,
  PAUSE_PLACE_DETAIL_ACTIONS, PAUSE_PLACES_THE_ACTION_NAMES, RISK_DETAIL_ACTIONS, RISK_KEPT_ON_ENDING, TEXT_SENT_ACTION, TEXT_SENT_DETAIL_PATTERN,
} from "../../src/activity/activity-details.ts";
import {
  ACTION_LABELS, ACTION_LABELS_BY_OUTCOME, OUTCOME_LABELS, OUTCOME_PREFIX_LABELS, OUTCOME_PREFIXES_ENDING_IN_ID, OUTCOMES_STATED_BY_ACTION_LABEL, REFUSAL_REASONS, REFUSED_OUTCOME_PREFIX,
} from "../../src/activity/activity-labels.ts";
import { REFUSED_RULE } from "../../src/activity/activity-tabs.ts";
import { PHONE_PAUSE_PLACES } from "../support/phone-pause-places.ts";

const HIDDEN_RECEPTOR_ACTIONS = ["broker.start", "signin.handed_back", "socket.refused", "unlock.no_pad", "unlock.swipe"];

const ANDROID = new URL("../../../../apps/android/", import.meta.url);
const BROKER = new URL("broker/src/main/kotlin/", ANDROID);

function readAndroid(path: string, root = ANDROID): string {
  return readFileSync(new URL(path, root), "utf8");
}

function readAuditSource(file: string): string {
  return readAndroid(`core/src/main/kotlin/receptor/core/audit/${file}`);
}

function readAuditKeysByName(source: string): Map<string, string> {
  return new Map([...source.matchAll(/^\s+([A-Z_]+)\("([^"]+)"\)/gm)].map((match) => [match[1], match[2]]));
}

const auditSource = readAuditSource("AuditAction.kt");
const auditKeys = readAuditKeysByName(auditSource);

test("every audit action that reaches the dashboard has one owner-facing label", () => {
  const keys = [...auditKeys.values()].filter((key) => !HIDDEN_RECEPTOR_ACTIONS.includes(key));
  const tools = readAndroid("core/src/main/kotlin/receptor/core/mcp/ToolName.kt");
  const toolKeys = readAuditKeysByName(tools);
  const runtime = [...auditSource.matchAll(/^\s+[A-Z_]+\(RUNTIME_PREFIX \+ ToolName\.([A-Z_]+)\.key\)/gm)].map((match) => {
    const key = toolKeys.get(match[1]);
    assert.ok(key, match[1]);
    return `runtime.${key}`;
  });
  assert.deepEqual(Object.keys(ACTION_LABELS).sort(), [...keys, ...runtime].sort());
  assert.ok(Object.values(ACTION_LABELS).every((label) => label.length > 0));
});

test("an action left without a label is one Receptor records for itself and the phone keeps off the dashboard", () => {
  const shownKeys = [...readAuditSource("ShownSystemAction.kt").matchAll(/^\s+[A-Z_]+\(AuditAction\.([A-Z_]+)\b/gm)].map((match) => auditKeys.get(match[1]));
  assert.ok(shownKeys.length > 0 && shownKeys.every((key) => key !== undefined));
  for (const action of HIDDEN_RECEPTOR_ACTIONS) {
    assert.ok([...auditKeys.values()].includes(action), action);
    assert.ok(!shownKeys.includes(action), action);
    assert.ok(!Object.hasOwn(ACTION_LABELS, action), action);
  }
});

test("every protocol exit code has an owner-facing outcome", () => {
  const exits = JSON.parse(readFileSync(new URL("../../../../protocol/exit-codes.json", import.meta.url), "utf8")) as Record<string, number>;
  for (const code of Object.values(exits)) assert.ok(OUTCOME_LABELS[`exit ${code}`], `exit ${code}`);
});

test("every outcome an action is labelled by has an owner-facing outcome, and the action keeps a label of its own", () => {
  for (const [action, labels] of Object.entries(ACTION_LABELS_BY_OUTCOME)) {
    assert.ok(ACTION_LABELS[action], action);
    for (const outcome of Object.keys(labels)) assert.ok(OUTCOME_LABELS[outcome], `${action} ${outcome}`);
  }
});

test("every way the phone records removing an app's answer has an owner-facing outcome", () => {
  const outcomes = [...readAuditKeysByName(readAuditSource("AppRemoval.kt")).values()];
  assert.deepEqual(outcomes, ["ok", "ask again"]);
  for (const outcome of outcomes) assert.ok(OUTCOME_LABELS[outcome], outcome);
  assert.equal(ACTION_LABELS_BY_OUTCOME["app.remove"]["ask again"], "Set an app to ask again");
});

test("only a success the action's label already says is left out of Activity, never a refusal or a failure", () => {
  assert.deepEqual(OUTCOMES_STATED_BY_ACTION_LABEL, { "app.allow": ["approved"], "app.remove": ["ask again"], "sms.send": ["sent"] });
  assert.equal(REFUSED_RULE.kind, "match");
  if (REFUSED_RULE.kind !== "match") return;
  for (const [action, outcomes] of Object.entries(OUTCOMES_STATED_BY_ACTION_LABEL)) {
    assert.ok(ACTION_LABELS[action], action);
    assert.ok(!REFUSED_RULE.actions.includes(action), action);
    for (const outcome of outcomes) {
      assert.ok(!REFUSED_RULE.outcomes.includes(outcome) && !REFUSED_RULE.outcomePrefixes.some((prefix) => outcome.startsWith(prefix)), `${action} ${outcome}`);
      assert.ok(!["Refused", "Failed", "Declined"].includes(OUTCOME_LABELS[outcome]), `${action} ${outcome}`);
    }
  }
});

test("details drop package names by the same rule as the app's Activity", () => {
  const feed = readAndroid("broker/src/main/kotlin/app/receptor/broker/activity/ActivityFeed.kt");
  const appPattern = /fun withoutPackages\(text: String\): String =\s+Regex\("([^"]+)"\)/.exec(feed)?.[1];
  assert.equal(appPattern?.replaceAll("\\\\", "\\"), `\\b${PACKAGE_NAME_PATTERN}\\b`);
});

test("every refusal reason in the protocol has owner words that read inside a sentence", () => {
  const reasons = JSON.parse(readFileSync(new URL("../../../../protocol/refusals.json", import.meta.url), "utf8")) as Record<string, unknown>;
  assert.deepEqual(Object.keys(REFUSAL_REASONS).sort(), Object.keys(reasons).sort());
  for (const words of Object.values(REFUSAL_REASONS)) assert.match(words, /^(?:[a-z]|Receptor )[^.]*[^.\s]$/, words);
});

test("every outcome the phone records for running code has an owner-facing outcome", () => {
  const source = readAndroid("core/src/main/kotlin/receptor/core/audit/ExecAuditDetail.kt");
  const constant = (name: string) => {
    const value = new RegExp(`const val ${name} = "([^"]+)"`).exec(source)?.[1];
    assert.ok(value, name);
    return value;
  };
  for (const name of ["STARTED", "JOB_STARTING", "JOB_ENDED"]) assert.ok(OUTCOME_LABELS[constant(name)], name);
  assert.equal(REFUSED_OUTCOME_PREFIX, constant("REFUSED_PREFIX"));
  for (const name of ["REFUSED_PREFIX", "JOB_PREFIX"]) assert.ok(OUTCOME_PREFIX_LABELS[constant(name)], name);
  assert.deepEqual(OUTCOME_PREFIXES_ENDING_IN_ID, [constant("JOB_PREFIX")]);
  assert.ok(OUTCOME_LABELS[`${constant("EXIT_PREFIX")}0`]);
});

test("the places a pause comes from are the ones the phone writes, and the two its action already names are the phone's own and the dashboard", () => {
  const pausedBy = readAndroid("core/src/main/kotlin/receptor/core/policy/PausedBy.kt");
  const constant = (name: string) => new RegExp(`const val ${name} = "([^"]+)"`).exec(pausedBy)?.[1];
  const others = (readdirSync(BROKER, { recursive: true }) as string[])
    .filter((file) => file.endsWith(".kt"))
    .flatMap((file) => [...readAndroid(file, BROKER).matchAll(/\bpause\("([^"]+)"\)/g)].map((match) => match[1]));
  assert.deepEqual({ here: constant("HERE"), dashboard: constant("DASHBOARD"), others: others.sort() }, PHONE_PAUSE_PLACES);
  assert.deepEqual(PAUSE_PLACES_THE_ACTION_NAMES, [PHONE_PAUSE_PLACES.here, PHONE_PAUSE_PLACES.dashboard]);
});

function findAuditActionKey(name: string): string {
  const key = auditKeys.get(name);
  assert.ok(key, name);
  return key;
}

test("a sandbox delete's detail is the agent's name and the sandbox, split where the phone's own Activity splits it", () => {
  const writes = readAndroid("broker/src/main/kotlin/app/receptor/broker/agents/OwnerPermissionSandboxWrites.kt");
  assert.match(writes, new RegExp(`AuditAction\\.SANDBOX_DELETE, "\\$agentName${DETAIL_PART_SEPARATOR}\\$\\{slot\\.key\\}"`));
  const lines = readAndroid("broker/src/main/kotlin/app/receptor/broker/activity/OwnerAndReceptorLines.kt");
  assert.ok(lines.includes(`AuditAction.SANDBOX_DELETE -> {
                val label = if (e.outcome == "requested") R.string.feed_sandbox_removal_requested else R.string.feed_deleted_sandbox
                app.getString(label, e.detail.substringBeforeLast("${DETAIL_PART_SEPARATOR}"))
            }`));
  assert.deepEqual(AGENT_AND_SANDBOX_DETAIL_ACTIONS, [findAuditActionKey("SANDBOX_DELETE")]);
});

test("a risky ability's entries keep the ability's title, without the ending a switch kept on adds or what it was used for", () => {
  const detail = readAndroid("core/src/main/kotlin/receptor/core/audit/RiskAuditDetail.kt");
  assert.equal(/const val KEPT_ON_SUFFIX = "([^"]+)"/.exec(detail)?.[1], RISK_KEPT_ON_ENDING);
  assert.match(detail, /fun toStoredTitle\(detail: String\): String = detail\.removeSuffix\(KEPT_ON_SUFFIX\)/);
  const risks = readAndroid("broker/src/main/kotlin/app/receptor/broker/risk/Risks.kt");
  assert.match(risks, /AuditAction\.RISK_ON, titleOf\(ability\) \+ RiskAuditDetail\.KEPT_ON_SUFFIX\)/);
  assert.match(risks, /AuditAction\.RISK_OFF, titleOf\(ability\)\)/);
  assert.match(risks, new RegExp(`AuditAction\\.RISK_USED, "\\$\\{s\\.title\\}${DETAIL_PART_SEPARATOR}\\$detail"`));
  const titles = [...detail.matchAll(/^\s+"([^"]+)" to RiskyAbilityId\./gm)].map((match) => match[1]);
  assert.ok(titles.length > 0);
  for (const title of titles) assert.ok(!title.includes(DETAIL_PART_SEPARATOR) && !title.endsWith(RISK_KEPT_ON_ENDING), title);
  assert.deepEqual(RISK_DETAIL_ACTIONS, ["RISK_ON", "RISK_OFF", "RISK_USED"].map(findAuditActionKey));
});

function listActionsWithDetail(): string[] {
  const share = readAndroid("core/src/main/kotlin/receptor/core/audit/SyncShare.kt");
  return ["DETAIL", "COMMAND"].flatMap((name) => {
    const set = new RegExp(`\\b${name}\\(\\s*setOf\\(([^)]*)\\)`).exec(share)?.[1];
    assert.ok(set, name);
    return [...set.matchAll(/AuditAction\.([A-Z_]+)/g)].map((match) => match[1]).filter((each) => !each.startsWith("RUNTIME_")).map(findAuditActionKey);
  });
}

function findPhoneString(name: string): string {
  const value = new RegExp(`<string name="${name}">([^<]+)</string>`).exec(readAndroid("broker/src/main/res/values/strings.xml"))?.[1];
  assert.ok(value, name);
  return value.replaceAll("\\'", "'");
}

test("every action labelled by its outcome or shown by its detail reaches the dashboard with its outcome and detail", () => {
  const withDetail = listActionsWithDetail();
  const shown = [
    ...Object.keys(ACTION_LABELS_BY_OUTCOME), ...NAME_AND_REF_DETAIL_ACTIONS, ...MISSING_AGENT_REF_DETAIL_ACTIONS, ...PAUSE_PLACE_DETAIL_ACTIONS,
    ...AGENT_AND_SANDBOX_DETAIL_ACTIONS, ...RISK_DETAIL_ACTIONS,
  ];
  for (const action of shown) assert.ok(withDetail.includes(action), action);
});

test("the allowed list the owner adds people to is People, the one place the phone records it", () => {
  const recorders = (readdirSync(BROKER, { recursive: true }) as string[])
    .filter((file) => file.endsWith(".kt") && /ownerDid\(AuditAction\.ALLOWLIST_(ADD|REMOVE)\b|record\([^)]*AuditAction\.ALLOWLIST_(ADD|REMOVE)\b/.test(readAndroid(file, BROKER)));
  assert.deepEqual(recorders, ["app/receptor/broker/ui/screens/agent/People.kt"]);
  assert.match(ACTION_LABELS[findAuditActionKey("ALLOWLIST_ADD")], / to People$/);
  assert.match(ACTION_LABELS[findAuditActionKey("ALLOWLIST_REMOVE")], / from People$/);
});

test("actions that reach the dashboard as only their name and time use the phone's words, and claim no result the phone may not have had", () => {
  const withDetail = listActionsWithDetail();
  const signIn = findAuditActionKey("GATEWAY_SIGN_IN");
  const lateShell = findAuditActionKey("SHELL_LATE_HEARTBEAT");
  const usageLimit = findAuditActionKey("GATEWAY_USAGE_LIMIT");
  for (const action of [signIn, lateShell, usageLimit]) assert.ok(!withDetail.includes(action), action);
  assert.equal(ACTION_LABELS[lateShell], findPhoneString("feed_shell_still_running"));
  const results = ["feed_linked_phone_to_account", "feed_didnt_link_phone_to_account"].map((name) => findPhoneString(name).replace(/ to %1\$s$/, ""));
  assert.deepEqual(results, ["Linked this phone", "Didn't link this phone"]);
  for (const result of results) assert.ok(!ACTION_LABELS[signIn].startsWith(result), ACTION_LABELS[signIn]);
  assert.equal(findPhoneString("feed_usage_limit"), "Usage limit reached.");
  assert.match(ACTION_LABELS[usageLimit], /^Reached a usage limit$/);
});

test("a command's reason field is the refusal the phone records, written beside its message only when a command fails", () => {
  const commandAudit = readAndroid("broker/src/main/kotlin/app/receptor/broker/commands/CommandAudit.kt");
  assert.equal(COMMAND_ACTION, findAuditActionKey("CMD"));
  assert.match(commandAudit, new RegExp(`"${COMMAND_REFUSAL_FIELD}" to failure\\?\\.reason,\\s+"msg" to failure\\?\\.message`));
  const commands = readAndroid("core/src/main/kotlin/receptor/core/cli/Commands.kt");
  assert.match(commands, /val reason: String\? get\(\) = refusal\?\.key/);
  const feed = readAndroid("broker/src/main/kotlin/app/receptor/broker/activity/ActivityFeed.kt");
  assert.match(feed, new RegExp(`val refusal = Refusal\\.find\\(s\\("${COMMAND_REFUSAL_FIELD}"\\)\\)`));
});

test("a sent text's detail is the person's name, their number in international form and the message, as the phone writes it", () => {
  const outbound = readAndroid("broker/src/main/kotlin/app/receptor/broker/approval/Outbound.kt");
  const smsSend = readAndroid("broker/src/main/kotlin/app/receptor/broker/phone/SmsSend.kt");
  assert.equal(TEXT_SENT_ACTION, findAuditActionKey("SMS_SEND"));
  assert.match(smsSend, /submitAndRecord\(request, actor, "to \$\{to\.name\} \$\{to\.number\}: \$\{text\.take\(300\)\}"\)/);
  assert.match(smsSend, /recordAudit\(actor, AuditAction\.SMS_SEND, detail, outcome\)/);
  assert.match(outbound, /val e164 = normalise\(number\)[^\n]*\n\s+save\(all\(\)\.filter \{ it\.number != e164 \} \+ StoredPerson\(name, e164\)\)/);
  assert.match(outbound, /PhoneNumberUtils\.formatNumberToE164\(number, iso\)/);
  const parsed = new RegExp(TEXT_SENT_DETAIL_PATTERN).exec("to Harbour Cycles +61400000000: Is the bike ready? Back at 5: ok");
  assert.deepEqual(parsed?.slice(1), ["Harbour Cycles", "+61400000000", "Is the bike ready? Back at 5: ok"]);
});
