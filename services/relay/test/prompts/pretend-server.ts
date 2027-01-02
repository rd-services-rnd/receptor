import { isDeviceList, deviceList, lostAnswer, UNAVAILABLE, unavailableDevice, type Devices } from "../../src/sets/set-devices.ts";
import { serveNamedCall } from "../../src/sets/named-call.ts";
import { protocol, result, ToolSurface, type Call } from "../../src/sets/set-protocol.ts";
import { readPhoneFile, readRecordedAnswers } from "./phone-file.ts";
import { PretendPhone, type PhoneCallRecord } from "./pretend-phone.ts";

const VERSION = "io.modelcontextprotocol/protocolVersion";

export interface PretendDevice {
  device: string;
  phone: PretendPhone;
  status: Devices[number]["status"];
  loses?: string;
}

export interface ServedPhone {
  file: string;
  setup?: string;
  status?: PretendDevice["status"];
  loses?: string;
}

export type ServedPhones = Record<string, ServedPhone>;

export interface ServedCall extends PhoneCallRecord {
  device: string;
  isAnswered: boolean;
}

export function openDevices(phones: ServedPhones): PretendDevice[] {
  return Object.entries(phones).map(([device, { file: name, setup, status = "online", loses }]) => {
    const file = readPhoneFile(name);
    return { device, status, loses, phone: new PretendPhone(file, readRecordedAnswers(file.system), setup) };
  });
}

export class PretendServer {
  readonly calls: ServedCall[] = [];
  private readonly devices: Devices;

  constructor(private readonly phones: PretendDevice[], private readonly surface: ToolSurface) {
    this.devices = phones.map(({ device, phone, status }) => ({ device, name: device, os: phone.system, status }));
  }

  async answer(message: Record<string, unknown>): Promise<Record<string, unknown> | null> {
    const target = protocol(message, buildHeaders(message), this.devices.map(({ device }) => device), this.surface);
    const reply = target instanceof Response ? target : await this.serve(target);
    return reply.status === 202 ? null : await reply.json() as Record<string, unknown>;
  }

  private async serve(target: Exclude<ReturnType<typeof protocol>, Response>): Promise<Response> {
    if (target.kind === "answered") return target.answer;
    const { call, device } = target;
    if (target.kind === "command") {
      if (isDeviceList(target.name, target.args.cmd)) return deviceList(call, target.args.cmd, this.devices);
      return this.askPhone(call, device, String(target.name), target.args);
    }
    const reply = await serveNamedCall(target, new Headers(), async () => this.devices, async (_, body) => {
      const { params } = JSON.parse(body) as { params: { name: string; arguments: Record<string, unknown> } };
      return this.askPhone(call, device, params.name, params.arguments);
    });
    if (reply === null) throw new Error("A pretend phone never signs out");
    return reply;
  }

  private askPhone(call: Call, wanted: unknown, tool: string, args: Record<string, unknown>): Response {
    const { device, phone, status, loses } = this.phones.find((candidate) => candidate.device === wanted)!;
    const line = String(args.cmd ?? args.path);
    const recordUnanswered = (ran: string) => this.calls.push({ device, isAnswered: false, line, ran, exit: UNAVAILABLE, output: "", isPlanned: true });
    if (status !== "online") {
      recordUnanswered("");
      return unavailableDevice(call, this.devices, device);
    }
    if (loses !== undefined && line.startsWith(`receptor ${loses} `) && !line.includes("--help")) {
      recordUnanswered(loses);
      return lostAnswer(call, device);
    }
    const seen = phone.calls.length;
    const answer = tool === "view" ? phone.view(String(args.path)) : phone.exec(String(args.cmd));
    this.calls.push(...phone.calls.slice(seen).map((record) => ({ device, isAnswered: true, ...record })));
    return result(call, answer);
  }
}

function buildHeaders({ method, params }: Record<string, unknown>): Headers {
  const { name, _meta } = (params ?? {}) as { name?: string; _meta?: Record<string, unknown> };
  const version = _meta?.[VERSION];
  if (typeof version !== "string") return new Headers();
  return new Headers({ "mcp-protocol-version": version, "mcp-method": String(method), ...name === undefined ? {} : { "mcp-name": name } });
}
