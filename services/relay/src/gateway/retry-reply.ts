import { pricingAddress as PRICING_ADDRESS } from "../../public-links.json";
import { FairUseLimit } from "../usage/limits.ts";
import { buildMessagePage } from "../owner/owner-pages.ts";
import { Tier } from "../usage/tier.ts";
import { PHONE_ANSWER_MAX_BYTES, readPhoneReplyText } from "./phone-reply-text.ts";

export const WHY: Record<"unknown" | "offline", [number, string]> = {
  unknown: [404, "There is no phone at this address."],
  offline: [503, "The phone is offline. Open Receptor on it and try again."],
};

export const NOT_LINKED: [number, string] = [403, "This phone isn't linked to a Receptor account."];

export const PHONE_DISCONNECTED: [number, string] = [503, "The phone disconnected before answering. It may already have acted on the request."];

const PHONE_DISCONNECTED_PAGE_TEXT = "The phone disconnected. Try again.";

export const GATEWAY_TIMEOUT: [number, string] = [504, "The phone didn't answer in time. Try again."];

export const WAKE_TIMEOUT: [number, string] = [503, "The phone didn't wake in time. Open Receptor on the phone and try again."];

export const TOO_MANY_READS: [number, string] = [429, "The dashboard asked this phone too often. Try again in a minute."];

export const TOO_MANY_HANDSHAKES: [number, string] = [429, "This account's agents are connecting too often. Try again in a minute."];

export const TOO_MANY_RENEWALS: [number, string] = [429, "This account's agents are renewing their sign-in too often. Try again in a minute."];

export const OVER_LIMIT_STATUS = 429;

export enum OverLimit {
  Upgradable = "upgradable",
  TopPlan = "top-plan",
  UpgradableData = "upgradable-data",
  TopPlanData = "top-plan-data",
  FileLinks = "file-links",
}

export const OVER_TIER_LIMIT = {
  [FairUseLimit.RequestsPerDay]: { [Tier.Free]: OverLimit.Upgradable, [Tier.Plus]: OverLimit.Upgradable, [Tier.Pro]: OverLimit.TopPlan },
  [FairUseLimit.BytesPerMonth]: { [Tier.Free]: OverLimit.UpgradableData, [Tier.Plus]: OverLimit.UpgradableData, [Tier.Pro]: OverLimit.TopPlanData },
};

const DAILY = "Daily limit reached.";
const MONTHLY = "Monthly data limit reached.";
const MORE = " More at " + PRICING_ADDRESS;
const LIMIT_TEXT: Record<OverLimit, [string, string]> = {
  [OverLimit.Upgradable]: [DAILY, MORE],
  [OverLimit.TopPlan]: [DAILY, ""],
  [OverLimit.UpgradableData]: [MONTHLY, MORE],
  [OverLimit.TopPlanData]: [MONTHLY, ""],
  [OverLimit.FileLinks]: ["This Receptor account has reached today's limit for file links.", ""],
};

const OVER_ADDRESS_FILE_LINKS_REACHED = "Too many file link requests from your network.";

const SECONDS_PER_MINUTE = 60;
const MINUTES_PER_HOUR = 60;
const SECONDS_PER_HOUR = SECONDS_PER_MINUTE * MINUTES_PER_HOUR;
const HOURS_SHOWN_BEFORE_DAYS = 48;
const HOURS_PER_DAY = 24;
const TRY_AGAIN = "Try again";

export function toWaitWords(seconds: number): string {
  const minutes = Math.ceil(seconds / SECONDS_PER_MINUTE);
  if (minutes <= 1) return "in a minute";
  if (minutes < MINUTES_PER_HOUR) return `in ${minutes} minutes`;
  const hours = Math.round(seconds / SECONDS_PER_HOUR);
  if (hours <= 1) return "in about an hour";
  if (hours < HOURS_SHOWN_BEFORE_DAYS) return `in about ${hours} hours`;
  return `in about ${Math.round(hours / HOURS_PER_DAY)} days`;
}

function buildTryAgainText(reached: string, retryAfterSeconds: number): string {
  return `${reached} ${TRY_AGAIN} ${toWaitWords(retryAfterSeconds)}.`;
}

export function buildOverLimitText(limit: OverLimit, retryAfterSeconds: number): string {
  const [reached, suffix] = LIMIT_TEXT[limit];
  return buildTryAgainText(reached, retryAfterSeconds) + suffix;
}

export function buildOverLimitReply(limit: OverLimit, retryAfterSeconds: number): Response {
  return buildRetryReply(OVER_LIMIT_STATUS, buildOverLimitText(limit, retryAfterSeconds), retryAfterSeconds);
}

export function buildOverAddressFileLinksReply(retryAfterSeconds: number): Response {
  return buildRetryReply(OVER_LIMIT_STATUS, buildTryAgainText(OVER_ADDRESS_FILE_LINKS_REACHED, retryAfterSeconds), retryAfterSeconds);
}

const RETRY_AFTER_SECONDS = 5;
const RETRY_AFTER = "Retry-After";

export function parseRetryAfterSeconds(header: string | null): number {
  const seconds = Number(header);
  return Number.isInteger(seconds) && seconds > 0 ? seconds : RETRY_AFTER_SECONDS;
}

export function isRetryReply(res: Response): boolean {
  return res.headers.has(RETRY_AFTER);
}

export function buildRetryReply(status: number, text: string, retryAfterSeconds = RETRY_AFTER_SECONDS): Response {
  return new Response(text + "\n", { status, headers: { "Content-Type": "text/plain; charset=utf-8", [RETRY_AFTER]: String(retryAfterSeconds) } });
}

export async function buildRetryPage(reply: Response, title: string): Promise<Response> {
  const text = await readPhoneReplyText(reply, PHONE_ANSWER_MAX_BYTES) ?? `${TRY_AGAIN}.`;
  const said = text.trim();
  const page = buildMessagePage(reply.status, title, said === PHONE_DISCONNECTED[1] ? PHONE_DISCONNECTED_PAGE_TEXT : said);
  page.headers.set(RETRY_AFTER, reply.headers.get(RETRY_AFTER) ?? String(RETRY_AFTER_SECONDS));
  return page;
}
