import type { Env } from "../env.ts";
import { MAX_BODY, readBodyBytes } from "./forward-input.ts";
import { GatewayPurpose } from "./gateway-frame.ts";
import { buildForwardedHeaders, discardPhoneReply, forwardToOwnedPhone, type PhoneReply } from "./gateway-forward.ts";
import { GatewayPath, UPLOAD_PATH_PREFIX } from "./gateway-path.ts";
import { parseRoutedValue } from "./gateway-route.ts";
import { buildMessagePage } from "../owner/owner-pages.ts";
import { buildUploadPage, buildUploadSentPage } from "./upload-pages.ts";
import { buildOverAddressFileLinksReply, buildRetryPage, isRetryReply, NOT_LINKED } from "./retry-reply.ts";

export const BYTES_PER_MB = 1_000_000;
export const UPLOAD_LIMIT_TEMPLATE = "Uploads through the Receptor address can be up to {mb} MB.";
const MEGABYTES_PLACEHOLDER = "{mb}";

export function buildUploadLimitText(maxBytes: number): string {
  return UPLOAD_LIMIT_TEMPLATE.replace(MEGABYTES_PLACEHOLDER, String(Math.floor(maxBytes / BYTES_PER_MB)));
}

export const FILE_LINK_RATE_LIMIT_PERIOD_SECONDS = 60;
export const NO_ADDRESS_KEY = "no-address";
const ADDRESS_HEADER = "CF-Connecting-IP";

export type FilePath = GatewayPath.Download | GatewayPath.UploadPage | GatewayPath.Upload;

const LINK_TOKEN = /^[A-Za-z0-9_-]{1,128}$/;
const NOT_ALLOWED_TEXT = "This address doesn't take requests from other sites.";
const TOO_LARGE_TITLE = "File too large";
const TOO_LARGE_TEXT = `${buildUploadLimitText(MAX_BODY)} Send a smaller file.`;
const PHONE_BODY_POLICY = "default-src 'none'; sandbox";
const PLAIN_TEXT = "text/plain; charset=utf-8";
const FILE_LINK_PAGE_TITLE = "Can't open this link";
const LINK_GONE_TEXT = "Ask the person who sent it for a new one.";
const UPLOAD_LINK_GONE_TEXT = "This upload link has expired or has been used.\n";
const PHONE_LINK_GONE_STATUSES: readonly number[] = [404, 410];

interface FileLink {
  phoneId: string;
  phonePath: string;
  token: string;
}

export async function serveFileLink(req: Request, url: URL, env: Env, routeKey: string, origin: string, path: FilePath, account: string | null = null): Promise<Response> {
  const isBrowser = (req.headers.get("Accept") ?? "").includes("text/html");
  const claimedOrigin = req.headers.get("Origin");
  if (claimedOrigin !== null && claimedOrigin !== origin) return new Response(isBrowser ? "Open the file link directly in your browser." : NOT_ALLOWED_TEXT, { status: 403, headers: { "Content-Type": PLAIN_TEXT } });
  const link = await parseFileLink(url.pathname, routeKey);
  if (link === null) return isBrowser ? buildLinkGonePage(404) : new Response("Not found", { status: 404 });
  if (env.FILE_LINK_LIMITER && !(await env.FILE_LINK_LIMITER.limit({ key: req.headers.get(ADDRESS_HEADER) ?? NO_ADDRESS_KEY })).success) return toBrowserRetryPage(buildOverAddressFileLinksReply(FILE_LINK_RATE_LIMIT_PERIOD_SECONDS), isBrowser);
  const body = path === GatewayPath.Upload ? await readBodyBytes(req) : "";
  if (body === null) return buildUploadTooLargeReply(req);
  const askPhone = (method: string, phonePath: string, headers: Record<string, string>, sent: string | Uint8Array) =>
    forwardToOwnedPhone(env, link.phoneId, account, method, new URL(phonePath, url), headers, sent, GatewayPurpose.FileLink, undefined, undefined, undefined, req.signal);
  if (path === GatewayPath.Upload) {
    const check = await askPhone("GET", UPLOAD_PATH_PREFIX + link.token, {}, "");
    if (check.kind !== "reply" || !check.res.ok) return toFileReply(check, path, isBrowser);
    await discardPhoneReply(check.res);
  }
  return toFileReply(await askPhone(req.method, link.phonePath + url.search, buildForwardedHeaders(req.headers, null), body), path, isBrowser);
}

async function toFileReply(reply: PhoneReply, path: FilePath, isBrowser: boolean): Promise<Response> {
  if (isBrowser && reply.kind === "not-linked") return buildLinkGonePage(NOT_LINKED[0]);
  const res = reply.kind === "reply" ? reply.res : buildNotLinkedReply();
  if (isBrowser && isRetryReply(res)) return buildRetryPage(res, FILE_LINK_PAGE_TITLE);
  if (PHONE_LINK_GONE_STATUSES.includes(res.status)) {
    if (isBrowser) return replacePhoneReply(res, buildLinkGonePage(res.status));
    if (path !== GatewayPath.Download) return replacePhoneReply(res, buildUploadLinkGoneReply(res.status));
  }
  if (path === GatewayPath.UploadPage && res.ok) return replacePhoneReply(res, buildUploadPage(buildUploadLimitText(MAX_BODY)));
  if (path === GatewayPath.Upload && res.ok && isBrowser) return replacePhoneReply(res, buildUploadSentPage());
  return withFileHeaders(res, path);
}

function toBrowserRetryPage(reply: Response, isBrowser: boolean): Promise<Response> | Response {
  return isBrowser ? buildRetryPage(reply, FILE_LINK_PAGE_TITLE) : reply;
}

function buildNotLinkedReply(): Response {
  return new Response(NOT_LINKED[1] + "\n", { status: NOT_LINKED[0] });
}

function buildLinkGonePage(status: number): Response {
  return buildMessagePage(status, FILE_LINK_PAGE_TITLE, LINK_GONE_TEXT);
}

function buildUploadLinkGoneReply(status: number): Response {
  return new Response(UPLOAD_LINK_GONE_TEXT, { status, headers: { "Content-Type": PLAIN_TEXT, "Cache-Control": "no-store" } });
}

async function replacePhoneReply(phoneReply: Response, replacement: Response): Promise<Response> {
  await discardPhoneReply(phoneReply);
  return replacement;
}

export async function parseFileLink(pathname: string, routeKey: string): Promise<FileLink | null> {
  const [, kind, routed, ...rest] = pathname.split("/");
  const route = await parseRoutedValue(routed, routeKey);
  if (route === null || !LINK_TOKEN.test(route.value)) return null;
  return { phoneId: route.phoneId, phonePath: `/${kind}/${[route.value, ...rest].join("/")}`, token: route.value };
}

function withFileHeaders(res: Response, path: FilePath): Response {
  res.headers.set("Cache-Control", "no-store");
  res.headers.set("X-Content-Type-Options", "nosniff");
  res.headers.set("Content-Security-Policy", PHONE_BODY_POLICY);
  res.headers.delete("Location");
  if (path !== GatewayPath.Download) res.headers.set("Content-Type", PLAIN_TEXT);
  return res;
}

function buildUploadTooLargeReply(req: Request): Response {
  if (!(req.headers.get("Accept") ?? "").includes("text/html")) return new Response(`${TOO_LARGE_TEXT}\n`, { status: 413, headers: { "Content-Type": PLAIN_TEXT } });
  return buildMessagePage(413, TOO_LARGE_TITLE, TOO_LARGE_TEXT);
}
