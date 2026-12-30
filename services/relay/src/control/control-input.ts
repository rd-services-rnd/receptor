import { isJsonObject, parseBearer, type PhoneBearer } from "../shared/logic.ts";
import { type EnrolGrant, EnrolRefusal, isGatewayEnrolment, parseEnrolGrant } from "../owner/enrol-grant.ts";
import { isSandboxSlot, parseUpdateBuild, type SandboxSlot, UPDATE_APK_PATH_PREFIX, UPDATE_FEED_PATH, UPDATE_RUNTIME_PATH_PREFIX, UPDATE_SANDBOX_PATH_PREFIX } from "./update-feed.ts";

import type { AdditionAnswer } from "../approval/phone-addition.ts";
import { findAdditionAgent, findFinishedAdditionAgent, PHONE_AGENTS_PATH } from "../api/phone-agents-replies.ts";
import { ACTIVITY_TOKEN_PATH, parseActivityTokenRegistration, type ActivityTokenRegistration, parsePushTokenRegistration, PUSH_TOKEN_PATH, type PushTokenRegistration } from "../phone/push-token.ts";

export type ControlRoute =
  | "home"
  | "version"
  | "enrol"
  | "phone"
  | "phone-delete"
  | "phone-link-code"
  | "phone-activity-token-put"
  | "phone-activity-token-delete"
  | "phone-agents"
  | "phone-addition"
  | "phone-addition-finish"
  | "phone-push-token-put"
  | "phone-push-token-delete"
  | "updates-feed"
  | "updates-apk"
  | "updates-runtime"
  | "updates-sandbox"
  | "missing";

export type ControlInput =
  | { kind: "home" }
  | { kind: "version" }
  | { kind: "enrol-gateway"; grant: EnrolGrant }
  | { kind: "phone"; id: string }
  | { kind: "phone-delete"; bearer: PhoneBearer }
  | { kind: "phone-link-code"; bearer: PhoneBearer }
  | { kind: "phone-activity-token-put"; bearer: PhoneBearer; token: ActivityTokenRegistration }
  | { kind: "phone-activity-token-delete"; bearer: PhoneBearer }
  | { kind: "phone-agents"; bearer: PhoneBearer }
  | { kind: "phone-addition"; bearer: PhoneBearer; agentId: string; device: string | null }
  | { kind: "phone-addition-finish"; bearer: PhoneBearer; agentId: string; answer: AdditionAnswer }
  | { kind: "phone-push-token-put"; bearer: PhoneBearer; token: PushTokenRegistration }
  | { kind: "phone-push-token-delete"; bearer: PhoneBearer }
  | { kind: "updates-feed"; bearer: PhoneBearer }
  | { kind: "updates-apk"; bearer: PhoneBearer; build: number }
  | { kind: "updates-runtime"; bearer: PhoneBearer; build: number }
  | { kind: "updates-sandbox"; bearer: PhoneBearer; slot: SandboxSlot; build: number }
  | { kind: "refused"; status: number; body: string | { error: string } };

export function parseControlRoute(path: string, method: string): ControlRoute {
  if (path === "/") return "home";
  if (path === "/v1/version" && method === "GET") return "version";
  if (path === "/v1/enrol" && method === "POST") return "enrol";
  if (path === "/v1/phone" && method === "DELETE") return "phone-delete";
  if (path === "/v1/phone/link-code" && method === "POST") return "phone-link-code";
  if (path === ACTIVITY_TOKEN_PATH && method === "PUT") return "phone-activity-token-put";
  if (path === ACTIVITY_TOKEN_PATH && method === "DELETE") return "phone-activity-token-delete";
  if (path === PHONE_AGENTS_PATH && method === "GET") return "phone-agents";
  if (method === "POST" && findAdditionAgent(path) !== null) return "phone-addition";
  if (method === "POST" && findFinishedAdditionAgent(path) !== null) return "phone-addition-finish";
  if (path === PUSH_TOKEN_PATH && method === "PUT") return "phone-push-token-put";
  if (path === PUSH_TOKEN_PATH && method === "DELETE") return "phone-push-token-delete";
  if (path === "/v1/phone") return "phone";
  if (path === UPDATE_FEED_PATH && method === "GET") return "updates-feed";
  if (path.startsWith(UPDATE_APK_PATH_PREFIX) && method === "GET") return "updates-apk";
  if (path.startsWith(UPDATE_RUNTIME_PATH_PREFIX) && method === "GET") return "updates-runtime";
  if (path.startsWith(UPDATE_SANDBOX_PATH_PREFIX) && method === "GET") return "updates-sandbox";
  return "missing";
}

const UNKNOWN_PHONE: ControlInput = { kind: "refused", status: 401, body: "Unknown phone" };
const NOT_FOUND: ControlInput = { kind: "refused", status: 404, body: "Not found" };
const BAD_ENROLMENT: ControlInput = { kind: "refused", status: 400, body: { error: "bad_enrolment" } };
const BAD_PUSH_TOKEN: ControlInput = { kind: "refused", status: 400, body: { error: "bad_push_token" } };
const BAD_ADDITION: ControlInput = { kind: "refused", status: 400, body: { error: "bad_addition" } };
const SIGN_IN_AGAIN: ControlInput = { kind: "refused", status: 403, body: { error: EnrolRefusal.SignInAgain } };

export interface ControlConfig {
  isGatewayConfigured: boolean;
}

export function parseControlInput(route: ControlRoute, path: string, authorization: string | null, body: unknown, config: ControlConfig): ControlInput {
  switch (route) {
    case "home": return { kind: "home" };
    case "version": return { kind: "version" };
    case "enrol": {
      if (!config.isGatewayConfigured) return NOT_FOUND;
      if (!isGatewayEnrolment(body)) return BAD_ENROLMENT;
      const grant = parseEnrolGrant(body);
      return grant === null ? SIGN_IN_AGAIN : { kind: "enrol-gateway", grant };
    }
    case "missing": return NOT_FOUND;
  }
  const bearer = parseBearer(authorization);
  if (!bearer) return UNKNOWN_PHONE;
  switch (route) {
    case "phone": return { kind: route, id: bearer.id };
    case "phone-delete":
    case "phone-link-code":
    case "phone-activity-token-delete":
    case "phone-agents":
    case "phone-push-token-delete":
    case "updates-feed": return { kind: route, bearer };
    case "phone-activity-token-put": {
      const token = parseActivityTokenRegistration(body);
      return token === null ? BAD_PUSH_TOKEN : { kind: route, bearer, token };
    }
    case "phone-push-token-put": {
      const token = parsePushTokenRegistration(body);
      return token === null ? BAD_PUSH_TOKEN : { kind: "phone-push-token-put", bearer, token };
    }
    case "phone-addition": {
      const agentId = findAdditionAgent(path);
      if (agentId === null || !isJsonObject(body)) return BAD_ADDITION;
      const { replaces = null } = body;
      return replaces === null || typeof replaces === "string" ? { kind: route, bearer, agentId, device: replaces } : BAD_ADDITION;
    }
    case "phone-addition-finish": {
      const agentId = findFinishedAdditionAgent(path);
      if (agentId === null || !isJsonObject(body)) return BAD_ADDITION;
      const { ticket, location } = body;
      return typeof ticket === "string" && typeof location === "string" ? { kind: route, bearer, agentId, answer: { ticket, location } } : BAD_ADDITION;
    }
    case "updates-apk": {
      const build = parseUpdateBuild(path.slice(UPDATE_APK_PATH_PREFIX.length));
      return build === null ? NOT_FOUND : { kind: "updates-apk", bearer, build };
    }
    case "updates-runtime": {
      const build = parseUpdateBuild(path.slice(UPDATE_RUNTIME_PATH_PREFIX.length));
      return build === null ? NOT_FOUND : { kind: "updates-runtime", bearer, build };
    }
    case "updates-sandbox": {
      const parts = path.slice(UPDATE_SANDBOX_PATH_PREFIX.length).split("/");
      const [slot, buildText] = parts;
      if (parts.length !== 2 || !isSandboxSlot(slot)) return NOT_FOUND;
      const build = parseUpdateBuild(buildText);
      return build === null ? NOT_FOUND : { kind: "updates-sandbox", bearer, slot, build };
    }
  }
}
