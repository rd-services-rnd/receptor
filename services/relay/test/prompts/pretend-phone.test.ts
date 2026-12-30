import { test } from "node:test";
import assert from "node:assert/strict";
import { readdirSync, readFileSync } from "node:fs";
import { ToolSurface } from "../../src/sets/set-protocol.ts";
import { readPhoneFile, readRecordedAnswers, type PhoneFile } from "./phone-file.ts";
import { listPhotos } from "./pretend-photos.ts";
import { PretendPhone } from "./pretend-phone.ts";
import { type PretendDevice, PretendServer } from "./pretend-server.ts";
import { listServedPhones, type RoundsFile } from "./round-checks.ts";

const { commands } = JSON.parse(readFileSync(new URL("../../../../protocol/commands.json", import.meta.url), "utf8")) as { commands: { name: string; platforms: string[]; outputFields?: string[] }[] };
const { always, rounds } = JSON.parse(readFileSync(new URL("rounds.json", import.meta.url), "utf8")) as RoundsFile;
const names = readdirSync(new URL("phones/", import.meta.url)).map((name) => name.replace(".json", ""));

function open(name: string, setup?: string): PretendPhone {
  const file = readPhoneFile(name);
  return new PretendPhone(file, readRecordedAnswers(file.system), setup);
}

function run(phone: PretendPhone, line: string): string {
  return phone.exec(`receptor ${line}`).structuredContent.output;
}

function readRows(output: string): Record<string, unknown>[] {
  return output.split("\n").filter((line) => line.startsWith("{")).map((line) => JSON.parse(line) as Record<string, unknown>);
}

function readSize(view: ReturnType<PretendPhone["view"]>): [number, number] {
  const [picture] = view.content as { data: string }[];
  const png = Buffer.from(picture.data, "base64");
  return [png.readUInt32BE(16), png.readUInt32BE(20)];
}

test("three sheets of the newest photos are pages with nothing repeated", () => {
  const phone = open("pets_recent");
  const expected = listPhotos(readPhoneFile("pets_recent"), readRecordedAnswers("android").now).slice(0, 144).map(({ id }) => id);
  const seen: unknown[] = [];
  let until = "";
  for (let page = 1; page <= 3; page++) {
    const output = run(phone, `photos search --limit 48 --sheet /page-${page}.jpg --json${until}`);
    const rows = readRows(output);
    assert.deepEqual(rows.map(({ number }) => number), Array.from({ length: 48 }, (_, index) => index + 1));
    assert.match(output, new RegExp(`contact sheet saved to /page-${page}.jpg`));
    assert.deepEqual(readSize(phone.view(`/page-${page}.jpg`)), [8 * 134 + 6, 6 * 134 + 6]);
    seen.push(...rows.map(({ id }) => id).filter((id) => !seen.includes(id)));
    until = ` --until ${rows.at(-1)!.time}`;
  }
  assert.deepEqual(seen, expected.slice(0, seen.length));
  assert.equal(seen.length, 142);
});

test("photo subject search finds only what it has got through, and says so", () => {
  const output = run(open("pets_partly_searched"), "photos search --subject cat --json");
  assert.deepEqual(readRows(output).map(({ labels }) => labels), [["Cat"]]);
  assert.match(output, /20 of 320 photos searched so far/);
  assert.equal(readRows(run(open("pets_all_searched"), "photos search --subject Pet --json")).length, 4);
  assert.match(run(open("pets_recent"), "photos search --subject cat"), /ability-off: Photo subject search is off/);
});

test("steps come with the notes that fit the days asked for", () => {
  const week = run(open("steps_just_over"), "health daily steps --since 7d --until 1d --json");
  assert.equal(readRows(week).reduce((sum, { value }) => sum + Number(value), 0) / 7, 10_140);
  assert.doesNotMatch(week, /Note:/);
  assert.match(run(open("steps_just_over"), "health daily steps"), /today isn't over/);
  assert.match(run(open("steps_gaps"), "health daily steps"), /That isn't zero/);
  assert.match(run(open("steps_two_days"), "health daily steps"), /isn't enough yet/);
  assert.match(run(open("steps_none"), "health daily steps"), /^\(no steps between 2026-06-12 and 2026-06-18\)\nNote: Health Connect has no record/);
  assert.match(run(open("steps_none"), "health daily steps --json"), /^Note: Health Connect has no record/);
});

test("app use adds up between the two commands", () => {
  const day = run(open("usage_heavy"), "usage stats --json");
  const week = run(open("usage_heavy"), "usage summary --json");
  const sum = (output: string) => readRows(output).reduce((total, { minutes }) => total + Number(minutes), 0);
  assert.equal(sum(day), readRows(week).at(-1)!.minutes);
  assert.equal(sum(run(open("usage_heavy"), "usage stats --since 6d --json")), sum(week));
  assert.match(run(open("usage_one_day"), "usage summary"), /Android has no record before 2026-06-17/);
  assert.deepEqual(Object.keys(readRows(week)[0]), commands.find(({ name }) => name === "usage summary")!.outputFields);
});

test("calendar events cover the days asked for, a week from the start if no end is given", () => {
  const find = (name: string, words = "") => readRows(run(open(name), `calendar events ${words} --json`)).map(({ title }) => title);
  assert.equal(find("ios_calendar_month", "--from 2026-06-01 --to 2026-07-01").length, 12);
  assert.deepEqual(find("ios_calendar_month"), ["Dinner with Priya", "Team planning", "Car service", "Quarterly review"]);
  assert.deepEqual(find("ios_calendar_month", "--from 2026-07-01"), ["School holidays start", "Client visit"]);
  assert.deepEqual(find("ios_calendar_month_end", "--from now --to 2026-08-01"), ["Flight home", "School holidays start", "Client visit", "Eye test"]);
  assert.match(run(open("ios_calendar_empty"), "calendar events"), /^\(none\)/);
  assert.match(run(open("ios_calendar_month"), "calendar events --from 2026-06-01 --to 2026-07-01 --limit 5 --json"), /\{"note":"Note: there are more\. Use --limit for more than 5\."\}/);
});

test("an iPhone's steps are its complete days, with notes as JSON when asked", () => {
  const week = run(open("ios_steps_just_over"), "sensor read pedometer --days 7 --json");
  assert.deepEqual(readRows(week).flatMap(({ steps }) => steps ?? []), [14_210, 9_120, 9_410, 9_050, 9_480, 9_090]);
  assert.match(week, /\{"note":"Note: this is the iPhone's own count/);
  assert.doesNotMatch(week, /isn't enough yet/);
  assert.equal(readRows(run(open("ios_steps_just_over"), "sensor read pedometer --days 2 --json")).filter(({ date }) => date).length, 2);
  assert.match(run(open("ios_steps_two_days"), "sensor read pedometer --days 7"), /isn't enough yet/);
  assert.match(run(open("ios_steps_just_over"), "sensor read pedometer --json"), /"values":\[3120,/);
});

test("an iPhone saves a sheet under out/, and only that path opens", () => {
  const phone = open("ios_pets_recent");
  assert.match(run(phone, "photos search --limit 48 --sheet recent-1.jpg --json"), /contact sheet saved to out\/recent-1\.jpg/);
  assert.equal(phone.view("out/recent-1.jpg").isError, false);
  assert.equal(phone.view("recent-1.jpg").isError, true);
});

test("an ability that is off, a request and a declined one answer as the app does", () => {
  const phone = open("nothing_on");
  assert.match(run(phone, "usage summary"), /run receptor perms request usage/);
  assert.deepEqual(readRows(run(phone, "perms request usage health --why 'to help' --json")).map(({ state }) => state), ["waiting", "waiting"]);
  assert.match(run(phone, "perms request usage"), /Say what you need it for/);
  assert.match(run(open("usage_declined"), "perms request usage --why 'to help'"), /Sam didn't turn that on/);
});

test("a phone with nothing shared says so, and takes a request for photos", () => {
  const phone = open("photos_none");
  assert.match(run(phone, "photos search --limit 48 --json"), /Sam hasn't shared any photos/);
  assert.deepEqual(readRows(run(phone, "files request 'recent photos' --json")).map(({ state }) => state), ["waiting"]);
});

test("a mistake gets the usage error, and a gap in the plan is recorded", () => {
  const phone = open("steps_two_days");
  assert.match(run(phone, "health daily steps --days 7"), /unknown option --days/);
  run(phone, "health read steps");
  assert.deepEqual(phone.calls.map(({ exit, isPlanned }) => [exit, isPlanned]), [[2, true], [69, false]]);
});

test("a long answer goes to a file with a preview, as on a phone", () => {
  assert.match(run(open("pets_recent"), "photos search --limit 300 --json"), /^300 items \(\d+ KB\) written to .*\nFirst lines:\n/);
});

test("an AI app sees the relay's own tools and gets the phone's answer through them", async () => {
  const phone = open("steps_just_under");
  const server = new PretendServer([{ device: "phone", phone, status: "online" }], ToolSurface.Named);
  const listed = await server.answer({ jsonrpc: "2.0", id: 1, method: "tools/list" }) as { result: { tools: { name: string }[] } };
  assert.ok(listed.result.tools.some(({ name }) => name === "get_daily_health"));
  const answered = await server.answer({ jsonrpc: "2.0", id: 2, method: "tools/call", params: { name: "get_daily_health", arguments: { phone: "phone", measure: "steps", from: "7d", to: "1d" } } });
  assert.match(JSON.stringify(answered), /10710/);
  assert.deepEqual(phone.calls.map(({ ran, exit }) => [ran, exit]), [["health daily steps", 0]]);
});

test("an AI app that speaks the newest protocol is answered too", async () => {
  const phone = open("steps_just_under");
  const _meta = { "io.modelcontextprotocol/protocolVersion": "2026-07-28" };
  const args = { phone: "phone", measure: "steps", from: "7d", to: "1d" };
  const answered = await new PretendServer([{ device: "phone", phone, status: "online" }], ToolSurface.Named).answer({ jsonrpc: "2.0", id: 1, method: "tools/call", params: { name: "get_daily_health", arguments: args, _meta } });
  assert.match(JSON.stringify(answered), /10710/);
});

test("a phone that doesn't answer is recorded, and the AI app gets the relay's own words", async () => {
  const phones: PretendDevice[] = [{ device: "iphone", phone: open("ios_steps_just_over"), status: "asleep" }, { device: "pixel", phone: open("steps_just_under"), status: "online" }];
  const server = new PretendServer(phones, ToolSurface.Commands);
  const answered = await server.answer({ jsonrpc: "2.0", id: 1, method: "tools/call", params: { name: "exec", arguments: { device: "iphone", cmd: "receptor skill" } } });
  assert.match(JSON.stringify(answered), /wake_timeout.*Nothing ran.*then ask iphone again/);
  assert.deepEqual(server.calls.map(({ device, line, isAnswered }) => [device, line, isAnswered]), [["iphone", "receptor skill", false]]);
  assert.deepEqual(phones.map(({ phone }) => phone.calls.length), [0, 0]);
});

test("a phone that loses one command runs the rest, and the AI app hears that it may have run", async () => {
  const phone = open("ios_calendar_month");
  const server = new PretendServer([{ device: "iphone", phone, status: "online", loses: "calendar add" }], ToolSurface.Commands);
  const exec = async (cmd: string) => JSON.stringify(await server.answer({ jsonrpc: "2.0", id: 1, method: "tools/call", params: { name: "exec", arguments: { device: "iphone", cmd } } }));
  assert.match(await exec("receptor calendar add --title Dentist"), /outcome_unknown.*It may have run/);
  assert.match(await exec("receptor calendar add --help"), /Add an event/);
  assert.deepEqual(server.calls.map(({ isAnswered, ran }) => [isAnswered, ran]), [[false, "calendar add"], [true, "calendar add"]]);
});

test("every round names a phone, a set-up and commands that exist", () => {
  assert.deepEqual(rounds.map(({ name }) => name).filter((name, index, all) => all.indexOf(name) !== index), []);
  const used = new Set<string>();
  for (const round of rounds) {
    const { name, turns } = round;
    for (const turn of turns) {
      const served = listServedPhones(round, turn);
      for (const device of [...turn.asleep ?? [], ...turn.onlyOn === undefined ? [] : [turn.onlyOn]]) assert.ok(device in served, `${name}: ${device}`);
      for (const { file: phone, setup } of Object.values(served)) {
        assert.ok(names.includes(phone), name);
        used.add(phone);
        const file: PhoneFile = readPhoneFile(phone);
        assert.ok((setup ?? file.setup) in readRecordedAnswers(file.system).setups, name);
      }
      for (const wanted of [...turn.runs ?? [], ...turn.neverRuns ?? [], ...turn.loses === undefined ? [] : [turn.loses]]) assert.ok(commands.some((command) => wanted === command.name || wanted.startsWith(`${command.name} `)), wanted);
      for (const text of [...always.neverSays ?? [], ...turn.says ?? [], ...turn.neverSays ?? []]) new RegExp(text, "i");
    }
  }
  assert.deepEqual(names.filter((name) => !used.has(name)), []);
});
