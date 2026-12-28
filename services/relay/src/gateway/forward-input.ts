export const MAX_BODY = 4 * 1024 * 1024;

export function buildTooLargeReply(): Response {
  return new Response("Request too large", { status: 413 });
}

export async function readBytesUpTo(body: ReadableStream<Uint8Array> | null, maxBytes: number, tooLargeReason?: string): Promise<Uint8Array | null> {
  if (body === null) return new Uint8Array();
  const chunks: Uint8Array[] = [];
  let sizeBytes = 0;
  const reader = body.getReader();
  for (;;) {
    const { done, value } = await reader.read();
    if (done) break;
    sizeBytes += value.byteLength;
    if (sizeBytes > maxBytes) {
      await reader.cancel(tooLargeReason);
      return null;
    }
    chunks.push(value);
  }
  const bytes = new Uint8Array(sizeBytes);
  let offset = 0;
  for (const chunk of chunks) {
    bytes.set(chunk, offset);
    offset += chunk.byteLength;
  }
  return bytes;
}

export async function readJsonUpTo(req: Request, maxBytes: number): Promise<unknown> {
  const bytes = await readBytesUpTo(req.body, maxBytes);
  if (bytes === null) return null;
  try {
    return JSON.parse(new TextDecoder().decode(bytes));
  } catch {
    console.warn("Request body unreadable");
    return null;
  }
}

export async function readBodyText(req: Request): Promise<string | null> {
  const bytes = await readBodyBytes(req);
  return bytes === null ? null : new TextDecoder().decode(bytes);
}

export async function readBodyBytes(req: Pick<Request, "method" | "headers" | "body">): Promise<Uint8Array | null> {
  if (Number(req.headers.get("Content-Length") ?? "0") > MAX_BODY) return null;
  return readBytesUpTo(req.body, MAX_BODY);
}
