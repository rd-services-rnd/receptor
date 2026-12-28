import { buildClientDocument, findClientDocument, parseRegistration, REGISTER_BODY_MAX_BYTES } from "./client-document.ts";
import { buildDiscoveryDocument } from "./gateway-discovery.ts";
import { buildTooLargeReply } from "./forward-input.ts";

const NO_STORE = { "Content-Type": "application/json", "Cache-Control": "no-store" };
const CLIENT_DOCUMENT_CACHE = "public, max-age=300";

export async function serveRegister(body: string, origin: string, key: string): Promise<Response> {
  if (new TextEncoder().encode(body).byteLength > REGISTER_BODY_MAX_BYTES) return buildTooLargeReply();
  const input = parseRegistration(body);
  if (input.kind === "refused") {
    return new Response(JSON.stringify({ error: input.error, error_description: input.description }), { status: 400, headers: NO_STORE });
  }
  return new Response(JSON.stringify(await buildClientDocument(input.client, origin, key)), { status: 201, headers: NO_STORE });
}

export async function serveClientDocument(pathname: string, origin: string, key: string): Promise<Response> {
  const document = await findClientDocument(pathname, origin, key);
  if (!document) return new Response("Not found", { status: 404 });
  return new Response(JSON.stringify(document), { headers: { "Content-Type": "application/json", "Cache-Control": CLIENT_DOCUMENT_CACHE } });
}

export function serveDiscovery(pathname: string, origin: string): Response {
  return new Response(JSON.stringify(buildDiscoveryDocument(pathname, origin)), { headers: { "Content-Type": "application/json", "Cache-Control": CLIENT_DOCUMENT_CACHE } });
}
