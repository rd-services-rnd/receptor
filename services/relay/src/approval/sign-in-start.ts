import { AUTHORIZE_PATH } from "../gateway/gateway-path.ts";

const STARTED_PARAM = "started_in";
const ANDROID_BROWSER = "android_browser";

export function markSignInStart({ headers }: Pick<Request, "headers">, url: URL): URL {
  if (url.pathname !== AUTHORIZE_PATH || !isTappedOnPage(headers) || !isAndroid(headers)) return url;
  const marked = new URL(url);
  marked.searchParams.set(STARTED_PARAM, ANDROID_BROWSER);
  return marked;
}

export function startedInAndroidBrowser(query: URLSearchParams): boolean {
  return query.get(STARTED_PARAM) === ANDROID_BROWSER;
}

export function dropSignInStart(query: URLSearchParams): void {
  query.delete(STARTED_PARAM);
}

function isTappedOnPage(headers: Headers): boolean {
  return headers.get("Sec-Fetch-Site") === "cross-site" && headers.get("Sec-Fetch-User") === "?1";
}

function isAndroid(headers: Headers): boolean {
  return headers.get("User-Agent")?.includes("Android") ?? false;
}
