import { isDeviceList, deviceList, type Devices } from "../../src/sets/set-devices.ts";
import { serveNamedCall } from "../../src/sets/named-call.ts";
import { protocol, result, ToolSurface } from "../../src/sets/set-protocol.ts";
import type { PretendPhone } from "./pretend-phone.ts";

const VERSION = "io.modelcontextprotocol/protocolVersion";

export class PretendServer {
  private readonly devices: Devices;

  constructor(private readonly phone: PretendPhone, private readonly device: string, system: string, private readonly surface: ToolSurface) {
    this.devices = [{ device, name: device, os: system as "android" | "ios", status: "online" }];
  }

  async answer(message: Record<string, unknown>): Promise<Record<string, unknown> | null> {
    const target = protocol(message, buildHeaders(message), [this.device], this.surface);
    const reply = target instanceof Response ? target : await this.serve(target);
    return reply.status === 202 ? null : await reply.json() as Record<string, unknown>;
  }

  private async serve(target: Exclude<ReturnType<typeof protocol>, Response>): Promise<Response> {
    if (target.kind === "answered") return target.answer;
    if (target.kind === "command") {
      if (isDeviceList(target.name, target.args.cmd)) return deviceList(target.call, target.args.cmd, this.devices);
      return result(target.call, this.askPhone(String(target.name), target.args));
    }
    const reply = await serveNamedCall(target, new Headers(), async () => this.devices, async (_, body) => {
      const { params } = JSON.parse(body) as { params: { name: string; arguments: Record<string, unknown> } };
      return result(target.call, this.askPhone(params.name, params.arguments));
    });
    if (reply === null) throw new Error("The pretend phone is never offline");
    return reply;
  }

  private askPhone(tool: string, args: Record<string, unknown>) {
    return tool === "view" ? this.phone.view(String(args.path)) : this.phone.exec(String(args.cmd));
  }
}

function buildHeaders({ method, params }: Record<string, unknown>): Headers {
  const { name, _meta } = (params ?? {}) as { name?: string; _meta?: Record<string, unknown> };
  const version = _meta?.[VERSION];
  if (typeof version !== "string") return new Headers();
  return new Headers({ "mcp-protocol-version": version, "mcp-method": String(method), ...name === undefined ? {} : { "mcp-name": name } });
}
