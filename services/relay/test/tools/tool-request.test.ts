import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { findNamedTool, LISTED_TOOLS, NAMED_TOOLS } from "../../src/tools/named-tools.ts";
import { buildToolRequest } from "../../src/tools/tool-request.ts";
import { GATEWAY_REPLY_TIMEOUT_MS } from "../../src/gateway/gateway-forward.ts";
import { sampleArguments, splitWords } from "../support/tool-samples.ts";

const { commands } = JSON.parse(readFileSync(new URL("../../../../protocol/commands.json", import.meta.url), "utf8")) as { commands: { name: string; platforms: string[]; flags: Record<string, boolean> }[] };
const WITHOUT_A_TOOL = ["skill", "update install"];

function build(name: string, args: object, platform: string | null = null) {
  return buildToolRequest(findNamedTool(name)!, { phone: "tablet", ...args }, platform);
}

function readCommand(name: string, args: object, platform: string | null = null): string {
  const request = build(name, args, platform);
  assert.equal(request.kind, "call");
  return request.kind === "call" ? request.call.arguments.cmd as string : "";
}

function findCommand(words: string[]) {
  return commands.filter(({ name }) => words.slice(1, 1 + name.split(" ").length).join(" ") === name).sort((a, b) => b.name.length - a.name.length);
}

test("every named tool is listed with the hints the stores ask for and hides how it runs", () => {
  assert.equal(new Set(LISTED_TOOLS.map(({ name }) => name)).size, NAMED_TOOLS.length);
  for (const tool of LISTED_TOOLS) {
    assert.deepEqual(Object.keys(tool), ["name", "title", "description", "inputSchema", "annotations"]);
    assert.ok(tool.name.length <= 64);
    for (const hint of ["readOnlyHint", "destructiveHint", "openWorldHint"] as const) assert.equal(typeof tool.annotations[hint], "boolean");
    assert.ok(!tool.annotations.readOnlyHint || !tool.annotations.destructiveHint);
  }
});

test("each tool runs a real command with options one phone accepts", () => {
  for (const tool of NAMED_TOOLS) {
    if (tool.run.kind !== "command" || tool.run.also) continue;
    const args = sampleArguments(tool);
    if (tool.run.viewWhen) delete args[tool.run.viewWhen];
    const request = buildToolRequest(tool, args, "ios");
    assert.equal(request.kind, "call", tool.name);
    const words = splitWords((request as { call: { arguments: { cmd: string } } }).call.arguments.cmd);
    const end = words.indexOf("--");
    const flags = words.slice(1, end < 0 ? undefined : end).filter((word) => word.startsWith("--")).map((word) => word.slice(2).split("=")[0]);
    const known = findCommand(words);
    assert.ok(known.length > 0, tool.name);
    assert.ok(known.some((command) => flags.every((flag) => flag in command.flags)), `${tool.name}: ${flags}`);
  }
});

test("every command has a tool except the ones left out on purpose", () => {
  const run = new Set(NAMED_TOOLS.flatMap(({ run, inputSchema }) => {
    switch (run.kind) {
      case "phones": return ["devices"];
      case "batch": return ["batch"];
      case "command": return run.commandFrom ? inputSchema.properties![run.commandFrom].enum!.map((word) => `${run.command} ${word}`) : [run.command, run.also ?? ""];
      default: return [];
    }
  }));
  assert.deepEqual([...new Set(commands.map(({ name }) => name))].filter((name) => !run.has(name)), WITHOUT_A_TOOL);
});

test("text from an agent stays one word whatever it holds", () => {
  for (const text of ["it's", "--all", "$(reboot)", "`id`", "a\nb", "; rm -rf /", "\"", "<<'EOF'", "'", ""]) {
    const cmd = readCommand("send_text", { to: "Sam", text });
    assert.deepEqual(splitWords(cmd), ["receptor", "sms", "send", "--json", "--", "Sam", text]);
  }
});

test("values are written the way the command expects them", () => {
  const cases: [string, object, string[]][] = [
    ["create_contact", { given_name: "Sam", phones: [{ label: "work", number: "0491570006" }, { number: "1" }] }, ["contacts", "add", "--given=Sam", "--phone=work:0491570006", "--phone=1", "--json"]],
    ["request_phone_access", { abilities: ["usage", "contacts"], reason: "it's for you" }, ["perms", "request", "--why=it's for you", "--json", "--", "usage", "contacts"]],
    ["request_phone_access", { abilities: ["calendar", "photos", "motion"], reason: "to review the trip" }, ["perms", "request", "--why=to review the trip", "--json", "--", "calendar", "photos", "motion"]],
    ["get_app_usage_summary", { from: "2026-10-14" }, ["usage", "summary", "--since=2026-10-14", "--json"]],
    ["create_file_link", { path: "/a b", hours: 3, one_download: true }, ["files", "share", "--ttl=3h", "--once", "--json", "--", "/a b"]],
    ["read_sensor", { sensor: "pedometer", days: 7 }, ["sensor", "read", "--days=7", "--json", "--", "pedometer"]],
    ["snooze_notification", { notification_id: "n1", minutes: 5 }, ["notif", "snooze", "--json", "--", "n1", "5m"]],
    ["find_texts", { containing: "parcel" }, ["events", "list", "--type=sms.received", "--match=text~parcel", "--json"]],
    ["create_automation", { schedule: "0 8 * * *", webhook_url: "https://a.example" }, ["trigger", "add", "--on=cron:0 8 * * *", "--webhook=https://a.example", "--json"]],
    ["tap_screen", { x: 3, y: 4 }, ["screen", "tap", "--at=3,4", "--json"]],
    ["swipe_screen", { from_x: 1, from_y: 2, to_x: 3, to_y: 4 }, ["screen", "swipe", "--json", "--", "1,2", "3,4"]],
    ["scroll_screen", { direction: "up", element_id: "e2" }, ["screen", "scroll", "--json", "--", "e2", "up"]],
    ["control_media", { action: "next" }, ["media", "next", "--json"]],
    ["send_app_intent", { extras: { a: "b=c" } }, ["app", "intent", "--extra=a=b=c", "--json"]],
    ["query_phone_data", { source: "content://x", columns: ["a", "b"], values: ["1", "2"] }, ["content", "query", "--projection=a,b", "--arg=1", "--arg=2", "--json", "--", "content://x"]],
    ["stop_location_history", {}, ["loc", "track", "--off", "--json"]],
    ["update_event", { event_id: "7", location: "", whole_series: false }, ["calendar", "edit", "--location=", "--json", "--", "7"]],
  ];
  for (const [name, args, words] of cases) assert.deepEqual(splitWords(readCommand(name, args)).slice(1), words, name);
});

test("a photo sheet takes as many photos as the phone draws", () => {
  const photo_ids = Array.from({ length: 48 }, (_, index) => `p${index}`);
  assert.equal(build("view_photo_sheet", { photo_ids }).kind, "call");
  assert.equal(build("view_photo_sheet", { photo_ids: [...photo_ids, "p48"] }).kind, "refused");
});

test("a camera reason reaches only the iPhone", () => {
  assert.match(readCommand("take_photo", { reason: "why" }, "ios"), /--why=why/);
  assert.doesNotMatch(readCommand("take_photo", { reason: "why" }, "android"), /--why/);
});

test("a call that waits gets time to finish", () => {
  for (const [args, seconds] of [[{ seconds: 200 }, 230], [{}, 130]] as const) {
    const request = build("wait_for_phone_event", args);
    assert.equal(request.kind === "call" && request.call.arguments.timeout_s, seconds);
  }
});

test("no tool can be asked to wait longer than the relay holds a request", () => {
  for (const { name, run, inputSchema } of NAMED_TOOLS) {
    if (run.kind !== "command" || run.waits === undefined) continue;
    const longest = build(name, { ...sampleArguments(findNamedTool(name)!), [run.waits]: inputSchema.properties![run.waits].maximum });
    assert.ok(longest.kind === "call" && (longest.call.arguments.timeout_s as number) * 1000 <= GATEWAY_REPLY_TIMEOUT_MS, name);
  }
});

test("files, pictures and code use the phone's own arguments", () => {
  assert.deepEqual(build("view_image_file", { path: "a.png", max_size: 512 }), { kind: "call", call: { name: "view", arguments: { path: "a.png", max_px: 512 } }, picture: null });
  assert.deepEqual(build("read_text_file", { path: "a.txt", lines: "1-3" }), { kind: "call", call: { name: "view", arguments: { path: "a.txt", lines: "1-3" } }, picture: null });
  assert.deepEqual(build("run_command", { command: "ls | wc", folder: "x", background: true }), { kind: "call", call: { name: "exec", arguments: { cmd: "ls | wc", cwd: "x", background: true } }, picture: null });
  const photo = build("view_photo", { photo_id: "p1" });
  assert.deepEqual(photo.kind === "call" && photo.picture, { maxPixels: 1024 });
});

test("a batch writes one command a line and names the action it refuses", () => {
  const actions = [{ tool: "delete_event", arguments: { event_id: "1" } }, { tool: "create_contact", arguments: { given_name: "O'Neil" } }];
  const lines = readCommand("batch_actions", { actions, keep_going: true, reason: "Tidy up" }).split("\n");
  assert.deepEqual(splitWords(lines[0]), ["receptor", "batch", "--keep-going", "--why=Tidy up", "--json", "<<EOF"]);
  assert.deepEqual(lines.slice(1).map(splitWords), [["receptor", "calendar", "delete", "--json", "--", "1"], ["receptor", "contacts", "add", "--given=O'Neil", "--json"], ["EOF"]]);
  for (const [action, text] of [
    [{ tool: "nope", arguments: {} }, /Action 1: there is no tool called nope/],
    [{ tool: "batch_actions", arguments: { actions: [] } }, /Action 1: batch_actions can't be part of a batch/],
    [{ tool: "view_photo", arguments: { photo_id: "1" } }, /can't be part of a batch/],
    [{ tool: "delete_event", arguments: {} }, /Action 1: `event_id` is needed/],
    [{ tool: "create_reminder", arguments: { title: "a\nEOF\nreceptor files list" } }, /line break/],
  ] as const) {
    const request = build("batch_actions", { actions: [action] });
    assert.match(request.kind === "refused" ? request.text : "", text);
  }
});

test("wrong arguments are refused in words before a phone is asked", () => {
  for (const [name, args, text] of [
    ["find_contacts", {}, /`query` is needed/],
    ["find_contacts", { query: 1 }, /`query` must be text/],
    ["find_contacts", { query: "a", limit: 1.5 }, /`limit` must be a whole number/],
    ["snooze_notification", { notification_id: "1", minutes: 0 }, /`minutes` must be from 1 to 1440/],
    ["find_contacts", { query: "a", colour: "red" }, /`colour` isn't an option here/],
    ["find_contacts", { query: "a", toString: "red" }, /`toString` isn't an option here/],
    ["press_phone_button", { button: "power" }, /`button` must be one of back/],
    ["view_photo_sheet", { photo_ids: ["p1"] }, /`photo_ids` needs at least 2/],
    ["read_sensor", { sensor: "pedometer", days: 8 }, /`days` must be from 1 to 7/],
    ["create_contact", { phones: [{ label: "work" }] }, /`number` is needed/],
    ["send_text", { to: "Sam", text: "a\0b" }, /can't be sent/],
  ] as const) {
    const request = build(name, args);
    assert.match(request.kind === "refused" ? request.text : "", text, name);
  }
});

test("access can be asked for by every ability the Android and iPhone apps have", () => {
  const listKeys = (path: string, line: RegExp) => [...readFileSync(new URL(`../../../../apps/${path}`, import.meta.url), "utf8").matchAll(line)].map(([, key]) => key);
  const android = listKeys("android/core/src/main/kotlin/receptor/core/abilities/AbilityId.kt", /^ {4}[A-Z_]+\("(\w+)"\),$/gm);
  const iphone = listKeys("ios/Sources/ReceptorCore/Commands/Ios/IosAbility.swift", /^ {4}case \w+ = "(\w+)"$/gm);
  assert.ok(android.includes("sensors") && iphone.includes("motion"));
  const { properties } = findNamedTool("request_phone_access")!.inputSchema as unknown as { properties: { abilities: { items: { enum: string[] } } } };
  assert.deepEqual([...properties.abilities.items.enum].sort(), [...new Set([...android, ...iphone])].sort());
});
