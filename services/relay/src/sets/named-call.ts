import { buildToolRequest, type PhoneToolCall } from "../tools/tool-request.ts";
import { followWithPicture } from "../tools/picture-reply.ts";
import { replaceUnknownCommand } from "../tools/older-phone-reply.ts";
import { toReasonText } from "../approval/approval-reason.ts";
import type { Devices } from "./set-devices.ts";
import { type NamedCall, result, toolError } from "./set-protocol.ts";

type SendToPhone = (headers: Headers, body: string) => Promise<Response | null>;

const MCP_NAME = "mcp-name";

export async function serveNamedCall(named: NamedCall, headers: Headers, listDevices: () => Promise<Devices>, sendToPhone: SendToPhone): Promise<Response | null> {
  const { call, device, tool, args, buildBody } = named;
  const isPlatformNeeded = tool.run.kind === "command" && tool.run.only !== undefined;
  const platform = isPlatformNeeded ? (await listDevices()).find((phone) => phone.device === device)?.os ?? null : null;
  const request = buildToolRequest(tool, args, platform);
  if (request.kind === "phones") return listPhones(named, await listDevices());
  if (request.kind === "refused") return toolError(call, request.text);
  const send = ({ name, arguments: phoneArgs }: PhoneToolCall) => sendToPhone(renameTool(headers, name), buildBody(name, phoneArgs));
  const reply = await send(request.call);
  const { picture } = request;
  if (reply === null) return reply;
  if (tool.run.kind === "command" && tool.run.mayNeedUpdate) {
    return replaceUnknownCommand(reply, tool.run.command, () => toolError(call, toReasonText("update_needed", device ?? "")));
  }
  if (picture === null) return reply;
  return followWithPicture(reply, async (path) =>
    await send({ name: "view", arguments: { path, ...(picture.maxPixels === undefined ? {} : { max_px: picture.maxPixels }) } }) ?? toolError(call, "The phone signed out before it could show the picture."));
}

function renameTool(headers: Headers, name: string): Headers {
  const renamed = new Headers(headers);
  if (renamed.has(MCP_NAME)) renamed.set(MCP_NAME, name);
  return renamed;
}

function listPhones({ call }: NamedCall, devices: Devices): Response {
  const phones = devices.map(({ device, os, ...rest }) => ({ phone: device, system: os, ...rest }));
  return result(call, { content: [{ type: "text", text: JSON.stringify({ phones }) }], isError: false, structuredContent: { phones } });
}
