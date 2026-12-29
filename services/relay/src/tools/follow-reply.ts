import { isJsonObject } from "../shared/logic.ts";

const EVENT_STREAM = "text/event-stream";
const EVENT_END = "\n\n";
const DATA = "data:";
const REPLY_MAX_CHARS = 1_000_000;

export type FollowUp = () => Promise<Response>;

export async function followReply(reply: Response, findFollowUp: (message: string) => FollowUp | null): Promise<Response> {
  if (!reply.ok || reply.body === null) return reply;
  if (reply.headers.get("content-type")?.startsWith(EVENT_STREAM)) return followEvents(reply, reply.body, findFollowUp);
  const text = await reply.text();
  const followUp = findFollowUp(text);
  return followUp === null ? new Response(text, reply) : followUp();
}

export function findCommandReply(message: string): Record<string, unknown> | null {
  const result = parseObject(message)?.result;
  return isJsonObject(result) && isJsonObject(result.structuredContent) ? { ...result.structuredContent, isError: result.isError === true } : null;
}

export function parseObject(text: string): Record<string, unknown> | null {
  if (!text.trimStart().startsWith("{")) return null;
  try {
    const value: unknown = JSON.parse(text);
    return isJsonObject(value) ? value : null;
  } catch {
    console.warn("Phone reply isn't JSON");
    return null;
  }
}

function readEventData(event: string): string {
  return event.split("\n").filter((line) => line.startsWith(DATA)).map((line) => line.slice(DATA.length).trimStart()).join("\n");
}

function followEvents(reply: Response, body: ReadableStream<Uint8Array>, findFollowUp: (message: string) => FollowUp | null): Response {
  const encoder = new TextEncoder();
  const decoder = new TextDecoder();
  let waiting = "";
  let followUp: FollowUp | null = null;
  const events = new TransformStream<Uint8Array, Uint8Array>({
    transform(chunk, controller) {
      waiting += decoder.decode(chunk, { stream: true });
      if (waiting.length > REPLY_MAX_CHARS) throw new Error("Phone reply is too long");
      for (let end = waiting.indexOf(EVENT_END); end >= 0; end = waiting.indexOf(EVENT_END)) {
        const event = waiting.slice(0, end);
        waiting = waiting.slice(end + EVENT_END.length);
        const found = findFollowUp(readEventData(event));
        if (found === null) controller.enqueue(encoder.encode(event + EVENT_END));
        else followUp = found;
      }
    },
    async flush(controller) {
      if (waiting !== "") controller.enqueue(encoder.encode(waiting));
      if (followUp === null) return;
      const next = await followUp();
      if (next.body === null) return;
      if (!next.headers.get("content-type")?.startsWith(EVENT_STREAM)) {
        controller.enqueue(encoder.encode(`event: message\n${DATA} ${await next.text()}${EVENT_END}`));
        return;
      }
      for (const reader = next.body.getReader(); ;) {
        const { value, done } = await reader.read();
        if (done) return;
        controller.enqueue(value);
      }
    },
  });
  return new Response(body.pipeThrough(events), reply);
}
