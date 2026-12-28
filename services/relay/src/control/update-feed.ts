import { isJsonObject } from "../shared/json-object.ts";
import { buildJsonReply, NO_STORE } from "../shared/json-reply.ts";

import relayProtocol from "../../../../protocol/relay.json";
import sandboxProtocol from "../../../../protocol/sandboxes.json";

export interface UpdatesEnv {
  UPDATES?: R2Bucket;
}

const { updates } = relayProtocol;

export const UPDATE_FEED_PATH = "/v1/updates/latest";
export const UPDATE_APK_PATH_PREFIX = "/v1/updates/apk/";
export const UPDATE_RUNTIME_PATH_PREFIX = "/v1/updates/runtime/";
export const UPDATE_SANDBOX_PATH_PREFIX = "/v1/updates/sandbox/";
export type SandboxSlot = keyof typeof sandboxProtocol.slots;
export const UPDATE_FEED_OBJECT = updates.feedObject;
export const SANDBOX_APK_FIELDS: readonly string[] = updates.sandboxApkFields;
export const NO_FEED_ERROR = updates.noFeedError;
export const MAX_BUILD = updates.maxBuild;
export const MAX_APK_BYTES = updates.maxApkBytes;
export const MAX_NOTES = updates.maxNotes;
export const MAX_NOTE_CHARS = updates.maxNoteChars;
export const UPDATE_FEED_FIELDS: readonly string[] = updates.feedFields;

const APK_CONTENT_TYPE = "application/vnd.android.package-archive";
const BUILD_SHAPE = /^[1-9]\d{0,9}$/;
const VERSION_SHAPE = /^\d{1,4}\.\d{1,4}\.\d{1,10}$/;
const COMMIT_SHAPE = /^[0-9a-f]{40}$/;
const DATE_SHAPE = /^\d{4}-\d{2}-\d{2}$/;
const SHA256_SHAPE = /^[0-9a-f]{64}$/;

interface ApkDigest {
  size: number;
  sha256: string;
}

export interface UpdateFeed extends ApkDigest {
  version: string;
  build: number;
  commit: string;
  date: string;
  notes: string[];
  runtime: ApkDigest;
  sandboxes: Partial<Record<SandboxSlot, ApkDigest>>;
}

export function buildApkObjectName(build: number): string {
  return updates.apkObject.replace("{build}", String(build));
}

export function buildRuntimeApkObjectName(build: number): string {
  return updates.runtimeApkObject.replace("{build}", String(build));
}

export function buildSandboxApkObjectName(slot: SandboxSlot, build: number): string {
  return updates.sandboxApkObject.replace("{slot}", slot).replace("{build}", String(build));
}

export function isSandboxSlot(key: string): key is SandboxSlot {
  return Object.hasOwn(sandboxProtocol.slots, key);
}

export function parseUpdateBuild(text: string): number | null {
  if (!BUILD_SHAPE.test(text)) return null;
  const build = Number(text);
  return build <= MAX_BUILD ? build : null;
}

function isWholeIn(value: unknown, max: number): value is number {
  return typeof value === "number" && Number.isInteger(value) && value >= 1 && value <= max;
}

function isCalendarDate(value: unknown): value is string {
  return typeof value === "string" && DATE_SHAPE.test(value) && !Number.isNaN(Date.parse(`${value}T00:00:00Z`))
    && new Date(`${value}T00:00:00Z`).toISOString().startsWith(value);
}

function isNoteList(value: unknown): value is string[] {
  return Array.isArray(value) && value.length <= MAX_NOTES
    && value.every((note) => typeof note === "string" && note.trim().length > 0 && note.length <= MAX_NOTE_CHARS);
}

function parseApkDigest(fields: Record<string, unknown>): ApkDigest | null {
  const { size, sha256 } = fields;
  if (!isWholeIn(size, MAX_APK_BYTES) || typeof sha256 !== "string" || !SHA256_SHAPE.test(sha256)) return null;
  return { size, sha256 };
}

function parseExactApkDigest(fields: unknown): ApkDigest | null {
  if (!isJsonObject(fields)) return null;
  const expectedFields = [...SANDBOX_APK_FIELDS].sort().join();
  if (Object.keys(fields).sort().join() !== expectedFields) return null;
  return parseApkDigest(fields);
}

function parseSandboxes(value: unknown): Partial<Record<SandboxSlot, ApkDigest>> | null {
  if (!isJsonObject(value)) return null;
  const sandboxes: Partial<Record<SandboxSlot, ApkDigest>> = {};
  for (const [slot, apk] of Object.entries(value)) {
    if (!isSandboxSlot(slot)) return null;
    const digest = parseExactApkDigest(apk);
    if (digest === null) return null;
    sandboxes[slot] = digest;
  }
  return sandboxes;
}

export function parseUpdateFeed(fields: unknown): UpdateFeed | null {
  if (!isJsonObject(fields)) return null;
  if (Object.keys(fields).sort().join() !== [...UPDATE_FEED_FIELDS].sort().join()) return null;
  const { version, build, commit, date, notes } = fields;
  const digest = parseApkDigest(fields);
  if (typeof version !== "string" || !VERSION_SHAPE.test(version)) return null;
  if (!isWholeIn(build, MAX_BUILD) || digest === null) return null;
  if (typeof commit !== "string" || !COMMIT_SHAPE.test(commit)) return null;
  if (!isCalendarDate(date) || !isNoteList(notes)) return null;
  const runtime = parseExactApkDigest(fields.runtime);
  if (runtime === null) return null;
  const sandboxes = parseSandboxes(fields.sandboxes);
  if (sandboxes === null) return null;
  return { version, build, commit, date, notes, ...digest, runtime, sandboxes };
}

function buildNoFeedReply(): Response {
  return buildJsonReply({ error: NO_FEED_ERROR }, 404, NO_STORE);
}

export async function serveUpdateFeed(bucket: R2Bucket): Promise<Response> {
  const object = await bucket.get(UPDATE_FEED_OBJECT);
  if (object === null) return buildNoFeedReply();
  const feed = parseUpdateFeed(await object.json().catch(() => null));
  if (feed === null) {
    console.warn("Update feed object is malformed");
    return buildNoFeedReply();
  }
  return buildJsonReply(feed, 200, NO_STORE);
}

export async function serveUpdateApk(bucket: R2Bucket, objectName: string): Promise<Response> {
  const object = await bucket.get(objectName);
  if (object === null) return new Response("Not found", { status: 404 });
  return new Response(object.body, { headers: { "Content-Type": APK_CONTENT_TYPE, ...NO_STORE } });
}
