import { PLATFORMS } from "../phone/phone-status.ts";

export type Platform = typeof PLATFORMS[number];

export function findPagePlatform(headers: Headers): Platform | null {
  const browser = headers.get("User-Agent") ?? "";
  if (/iPhone|iPad/.test(browser)) return "ios";
  return browser.includes("Android") ? "android" : null;
}
