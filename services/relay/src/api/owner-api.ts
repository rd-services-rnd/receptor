import type { ConnectionRecord } from "../phone/connection-records.ts";
import type { RelayRefusalKind } from "../phone/phone-status.ts";

export enum ApiPath {
  Overview = "/api/overview",
  PhoneConnections = "/api/phone/connections",
  PhoneActivity = "/api/phone/activity",
  PhoneHistory = "/api/phone/history",
  Plans = "/api/plans",
  Pause = "/api/pause",
  DisconnectAgents = "/api/agents/disconnect",
  SignOutAgentSignIn = "/api/agents/sign-out",
  RemoveAgentPhone = "/api/agents/remove-phone",
  RenameAgentPhone = "/api/agents/rename-phone",
  AddAgentPhone = "/api/agents/add-phone",
  DisconnectConnection = "/api/phone/disconnect-connection",
  DisconnectPhone = "/api/phone/disconnect-all",
  ClearPhone = "/api/phone/clear",
  UpdatePhone = "/api/phone/update",
  UnlinkPhone = "/api/phone/unlink",
  LinkPhone = "/api/phone/link",
  CheckApproval = "/api/approval/check",
  RevokeAppleSignIn = "/api/account/revoke-apple",
}

export enum PagePath {
  Phones = "/",
  Agents = "/agents",
  Phone = "/phones",
  Plan = "/plan",
  Settings = "/settings",
  LinkPhone = "/link-phone",
}

export enum PhoneTab {
  Agents = "agents",
  Activity = "activity",
  History = "history",
}

export function toAgentPath(agentId: string): string {
  return `${PagePath.Agents}/${encodeURIComponent(agentId)}`;
}

export function toPhonePath(phoneId: string, tab: PhoneTab = PhoneTab.Agents): string {
  const path = `${PagePath.Phone}/${encodeURIComponent(phoneId)}`;
  return tab === PhoneTab.Agents ? path : `${path}/${tab}`;
}

export enum ApiError {
  SignedOut = "sign_in_required",
  UnreadableRequest = "unreadable_request",
  UnknownPhone = "unknown_phone",
  UnknownAgent = "unknown_agent",
  UnknownAgentPhone = "unknown_agent_phone",
  UnknownSignIn = "unknown_sign_in",
  NotSetUp = "not_set_up",
}

export interface ApiFailure {
  error: ApiError;
}

export interface Overview {
  atMs: number;
  accountLabel: string | null;
  receptorAddress: string;
  canDeleteAccount: boolean;
  hasPlans: boolean;
  hasAgents: boolean;
  phonesMax: number;
  phones: Phone[];
  agents: Agent[];
  usage: Usage;
}

export interface Phone {
  id: string;
  name: string;
  platform: "android" | "ios" | null;
  isConnected: boolean;
  lastSeenAtMs: number | null;
  appVersion: string | null;
  isOfferedToAgents: boolean;
  refusals: Partial<Record<RelayRefusalKind, { latestMs: number; count: number }>>;
  agentsToDrop: number;
}

export enum AgentState {
  SigningIn = "signing_in",
  SignedIn = "signed_in",
  SignedOut = "signed_out",
  Ending = "ending",
}

export interface Agent {
  id: string;
  appName: string | null;
  appHost: string | null;
  state: AgentState;
  signedInAtMs: number | null;
  signInEndsAtMs: number | null;
  lastUsedAtMs: number | null;
  callsToday: number;
  phones: AgentPhone[];
  signIns: AgentSignIn[];
  endingPhoneIds: string[];
}

export interface AgentSignIn {
  id: string;
  signedInAtMs: number | null;
  lastUsedAtMs: number | null;
  phoneIds: string[];
}

export interface AgentPhone {
  phoneId: string;
  device: string;
  isSignedOut: boolean;
}

export interface Usage {
  callsToday: number;
  callsResetAtMs: number;
  bytesThisMonth: number;
  bytesResetAtMs: number;
  limits: UsageLimits | null;
  planName: string | null;
}

export interface UsageLimits {
  callsPerDay: number;
  bytesPerMonth: number;
}

export enum PhoneReadFailure {
  Offline = "offline",
  NoAnswer = "no_answer",
  NeedsUpdate = "needs_update",
  Private = "private",
  TooManyReads = "too_many_reads",
  Unreadable = "unreadable",
}

export type PhoneRead<T> = ({ kind: "read"; atMs: number } & T) | { kind: "failed"; reason: PhoneReadFailure };

export interface PhoneConnection {
  ref: string;
  agentId: string | null;
  name: string;
  client: string | null;
  mode: string | null;
  isPaused: boolean;
  createdMs: number | null;
  signedInMs: number | null;
  lastGoodCallMs: number | null;
  lastRefusal: { atMs: number; reason: string } | null;
  signIn: { state: "valid" | "ends_soon" | "signed_out" | "unknown"; reason: string | null; refreshExpiresMs: number | null; lastRefreshMs: number | null };
  callsToday: number | null;
}

export interface ActivityEntry {
  seq: number;
  ts: number;
  action: string;
  connection: string | null;
  detail: string | null;
  outcome: string | null;
}

export type PhoneConnectionsReply = PhoneRead<{ connections: PhoneConnection[] }>;
export type PhoneActivityReply = PhoneRead<{ entries: ActivityEntry[]; hasMore: boolean }>;

export interface PhoneHistoryReply {
  records: ConnectionRecord[];
}

export interface PlansReply {
  current: string;
  offers: PlanOffer[];
  taxNote: string;
  portalUrl: string | null;
  checkout: Checkout | null;
}

export interface PlanOffer {
  tier: string;
  name: string;
  limits: UsageLimits | null;
  prices: PlanPrice[];
}

export interface PlanPrice {
  interval: "monthly" | "yearly";
  text: string;
  priceId: string | null;
}

export interface Checkout {
  scriptUrl: string;
  environment: "sandbox" | "production";
  clientToken: string;
  customData: Record<string, string>;
}

export enum PhoneResult {
  Done = "done",
  Offline = "offline",
  NoAnswer = "no_answer",
  Refused = "refused",
  NeedsUpdate = "needs_update",
  NotSetUp = "not_set_up",
}

export interface PhoneOutcome {
  phoneId: string;
  result: PhoneResult;
}

export interface PauseRequest {
  phoneId: string;
  ref: string | null;
}

export interface PauseReply {
  phone: PhoneOutcome;
}

export const AGENTS_AT_ONCE_MAX = 100;

export interface DisconnectAgentsRequest {
  agentIds: string[];
}

export interface AgentOutcome {
  agentId: string;
  isFound: boolean;
  isCutOff: boolean;
  phones: PhoneOutcome[];
}

export interface DisconnectAgentsReply {
  agents: AgentOutcome[];
}

export interface SignOutAgentSignInRequest {
  agentId: string;
  signInId: string;
}

export interface RemoveAgentPhoneRequest {
  agentId: string;
  phoneId: string;
}

export interface RenameAgentPhoneRequest extends RemoveAgentPhoneRequest {
  device: string;
}

export type RenameAgentPhoneReply = { kind: "renamed" } | { kind: "refused"; reason: "taken" | "unusable" };

export interface DisconnectConnectionRequest {
  phoneId: string;
  ref: string;
}

export interface PhoneRequest {
  phoneId: string;
}

export interface CutOffReply {
  isCutOff: boolean;
  phones: PhoneOutcome[];
}

export interface ClearPhoneRequest extends PhoneRequest {
  what: "refusals" | "history";
}

export interface UpdatePhoneRequest extends PhoneRequest {
  name: string;
  isOfferedToAgents: boolean;
}

export type UpdatePhoneReply = { kind: "saved" } | { kind: "refused"; reason: "unusable" };

export interface LinkPhoneRequest {
  code: string;
  replacedPhoneId: string | null;
}

export type LinkPhoneReply = { kind: "linked"; phoneId: string } | { kind: "refused"; reason: LinkRefusal };

export enum LinkRefusal {
  CodeUnusable = "code_unusable",
  AccountFull = "account_full",
  TooManyTries = "too_many_tries",
  AddressGone = "address_gone",
}

export interface RevokeAppleSignInRequest {
  isDeletingAccount: true;
}

export enum AppleRevocation {
  Revoked = "revoked",
  NotUsed = "not_used",
  Failed = "failed",
  NotSetUp = "not_set_up",
}

export interface RevokeAppleSignInReply {
  result: AppleRevocation;
}

export interface DoneReply {
  isDone: true;
}
