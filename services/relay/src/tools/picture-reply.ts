import { isJsonObject } from "../shared/logic.ts";

const EVENT_STREAM = "text/event-stream";
const EVENT_END = "\n\n";
const DATA = "data:";
const REPLY_MAX_CHARS = 1_000_000;

export async function followWithPicture(reply: Response, openPicture: (path: string) => Promise<Response>): Promise<Response> {
  if (!reply.ok || reply.body === null) return reply;
  if (reply.headers.get("content-type")?.startsWith(EVENT_STREAM)) return streamPicture(reply, reply.body, openPicture);
  const text = await reply.text();
  const path = findPicturePath(text);
  return path === null ? new Response(text, reply) : openPicture(path);
}

export function findPicturePath(message: string): string | null {
  const result = parseObject(message)?.result;
  const output = isJsonObject(result) && result.isError !== true && isJsonObject(result.structuredContent) ? result.structuredContent.output : null;
  if (typeof output !== "string") return null;
  for (const line of output.split("\n")) {
    const path = parseObject(line)?.path;
    if (typeof path === "string") return path;
  }
  return null;
}

function parseObject(text: string): Record<string, unknown> | null {
  if (!text.trimStart().startsWith("{")) return null;
  try {
    const value: unknown = JSON.parse(text);
    return isJsonObject(value) ? value : null;
  } catch {
    console.warn("Picture reply isn't JSON");
    return null;
  }
}

function readEventData(event: string): string {
  return event.split("\n").filter((line) => line.startsWith(DATA)).map((line) => line.slice(DATA.length).trimStart()).join("\n");
}

function streamPicture(reply: Response, body: ReadableStream<Uint8Array>, openPicture: (path: string) => Promise<Response>): Response {
  const encoder = new TextEncoder();
  const decoder = new TextDecoder();
  let waiting = "";
  let path: string | null = null;
  const events = new TransformStream<Uint8Array, Uint8Array>({
    transform(chunk, controller) {
      waiting += decoder.decode(chunk, { stream: true });
      if (waiting.length > REPLY_MAX_CHARS) throw new Error("Picture reply is too long");
      for (let end = waiting.indexOf(EVENT_END); end >= 0; end = waiting.indexOf(EVENT_END)) {
        const event = waiting.slice(0, end);
        waiting = waiting.slice(end + EVENT_END.length);
        const found = findPicturePath(readEventData(event));
        if (found === null) controller.enqueue(encoder.encode(event + EVENT_END));
        else path = found;
      }
    },
    async flush(controller) {
      if (waiting !== "") controller.enqueue(encoder.encode(waiting));
      if (path === null) return;
      const picture = await openPicture(path);
      if (picture.body === null) return;
      if (!picture.headers.get("content-type")?.startsWith(EVENT_STREAM)) {
        controller.enqueue(encoder.encode(`event: message\n${DATA} ${await picture.text()}${EVENT_END}`));
        return;
      }
      for (const reader = picture.body.getReader(); ;) {
        const { value, done } = await reader.read();
        if (done) return;
        controller.enqueue(value);
      }
    },
  });
  return new Response(body.pipeThrough(events), reply);
}
