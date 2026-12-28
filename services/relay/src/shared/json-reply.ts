export const JSON_TYPE = "application/json";

export const NO_STORE = { "Cache-Control": "no-store" };

export function buildJsonReply(body: unknown, status = 200, headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json", ...headers } });
}

export function isJsonType(contentType: string | null): boolean {
  return (contentType ?? "").split(";")[0].trim().toLowerCase() === JSON_TYPE;
}
