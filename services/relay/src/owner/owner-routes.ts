import { AUTHORIZE_PATH, AUTHORIZE_WAIT_PATH, DASHBOARD_PATH, DELETE_ACCOUNT_PATH, DEVICES_PATH, ENROL_PATH, GatewaySite, LINK_PATH, OTHER_ACCOUNT_PATH, SIGN_OUT_PATH, SIGNIN_PATH } from "../gateway/gateway-path.ts";
import { serveDisconnectAgents, serveRemoveAgentPhone, serveRenameAgentPhone, serveSignOutAgentSignIn } from "../api/agent-commands.ts";
import { ApiPath, PagePath } from "../api/owner-api.ts";
import { serveOverview } from "../api/overview.ts";
import { serveClearPhone, serveDisconnectConnection, serveDisconnectPhone, serveLinkPhone, servePause, serveUnlinkPhone, serveUpdatePhone } from "../api/phone-commands.ts";
import { servePhoneActivity, servePhoneConnections, servePhoneHistory } from "../api/phone-reads.ts";
import { servePlans } from "../api/plans.ts";
import {
  parseClearPhoneRequest, parseDisconnectAgentsRequest, parseDisconnectConnectionRequest, parseLinkPhoneRequest, parsePauseRequest, parsePhoneRequest,
  parseRemoveAgentPhoneRequest, parseRenameAgentPhoneRequest, parseRevokeAppleSignInRequest, parseSignOutAgentSignInRequest, parseUpdatePhoneRequest,
} from "../api/request-input.ts";
import { serveDashboard, serveDeleteAccountPage, serveFirstDashboardPage } from "../dashboard/dashboard-page.ts";
import { parseApprovalCheck, serveAddAgentPhone, serveApprovalAction, serveApprovalCheck, serveApprovalPage, serveSignInChoice, serveStartSignIn } from "../approval/approval-routes.ts";
import { serveRevokeAppleSignIn } from "./apple-revocation.ts";
import { serveEnrol, serveEnrolPage } from "./owner-enrol.ts";
import { serveLink, serveLinkPage } from "./owner-link.ts";
import { serveAgentsOnDashboard } from "./agents-page.ts";
import type { OwnerRequest, SignedInRequest } from "./owner-request.ts";
import { serveOtherAccount, serveSignIn, serveSignInPage, serveSignOut } from "./owner-sign-in.ts";
import type { RelaySession } from "./relay-session.ts";

export enum SessionNeed {
  None = "none",
  UnlessSetupKey = "unless-setup-key",
  AgentSignIn = "agent-sign-in",
  Dashboard = "dashboard",
}

export enum BodyKind {
  None = "none",
  Form = "form",
  Json = "json",
}

export enum OriginRule {
  Any = "any",
  SameOrigin = "same-origin",
}

export enum AnswerKind {
  Page = "page",
  Json = "json",
}

type Answer = Response | Promise<Response>;
export type RouteRequest = OwnerRequest & { session: RelaySession | null };

export interface OwnerRoute {
  method: "GET" | "POST";
  path: string;
  sites: readonly GatewaySite[];
  need: SessionNeed;
  origin: OriginRule;
  body: BodyKind;
  answers: AnswerKind;
  serve: (request: RouteRequest, body: string) => Answer;
}

const ANY_SITE = Object.values(GatewaySite);
const GATEWAY_SITES = [GatewaySite.Gateway, GatewaySite.GatewayAndDashboard];
const DASHBOARD_SITES = [GatewaySite.Dashboard, GatewaySite.GatewayAndDashboard];

const AGENT_SIGN_IN = { sites: GATEWAY_SITES, need: SessionNeed.AgentSignIn };
const DASHBOARD_API = { sites: ANY_SITE, need: SessionNeed.Dashboard };

type RouteShape = Pick<OwnerRoute, "path" | "sites" | "need">;

const UNREADABLE_BODY = "Unreadable owner request";

export class UnreadableBody extends Error {
  constructor() { super(UNREADABLE_BODY); }
}

function page(shape: RouteShape, serve: (request: RouteRequest) => Answer): OwnerRoute {
  return { ...shape, method: "GET", origin: OriginRule.Any, body: BodyKind.None, answers: AnswerKind.Page, serve };
}

function read(shape: RouteShape, serve: (request: SignedInRequest) => Answer): OwnerRoute {
  return { ...page(shape, signedIn(serve)), answers: AnswerKind.Json };
}

function form(shape: RouteShape, serve: (request: RouteRequest, fields: URLSearchParams) => Answer): OwnerRoute {
  return { ...shape, method: "POST", origin: OriginRule.SameOrigin, body: BodyKind.Form, answers: AnswerKind.Page, serve: (request, body) => serve(request, new URLSearchParams(body)) };
}

function signedInForm(shape: RouteShape, serve: (request: SignedInRequest, fields: URLSearchParams) => Answer): OwnerRoute {
  return form(shape, (request, fields) => signedIn((owner) => serve(owner, fields))(request));
}

function command<T>(shape: RouteShape, parse: (body: string) => T | null, serve: (request: SignedInRequest, input: T) => Answer): OwnerRoute {
  return {
    ...shape, method: "POST", origin: OriginRule.SameOrigin, body: BodyKind.Json, answers: AnswerKind.Json,
    serve: (request, body) => {
      const input = parse(body);
      if (input === null) throw new UnreadableBody();
      return signedIn((owner) => serve(owner, input))(request);
    },
  };
}

function signedIn(serve: (request: SignedInRequest) => Answer): (request: RouteRequest) => Answer {
  return (request) => {
    const { session } = request;
    if (session === null) throw new Error("Owner route served without a session");
    return serve({ ...request, session });
  };
}

const DASHBOARD_PAGES: readonly string[] = [
  PagePath.Agents, `${PagePath.Agents}/{agent}`, `${PagePath.Phone}/{phone}`, `${PagePath.Phone}/{phone}/{tab}`, PagePath.Plan, PagePath.Settings, PagePath.LinkPhone,
];

export const OWNER_ROUTES: readonly OwnerRoute[] = [
  page({ path: SIGNIN_PATH, sites: ANY_SITE, need: SessionNeed.None }, serveSignInPage),
  form({ path: SIGNIN_PATH, sites: ANY_SITE, need: SessionNeed.None }, serveSignIn),
  { method: "POST", path: SIGN_OUT_PATH, sites: ANY_SITE, need: SessionNeed.None, origin: OriginRule.SameOrigin, body: BodyKind.None, answers: AnswerKind.Json, serve: serveSignOut },
  form({ path: OTHER_ACCOUNT_PATH, sites: GATEWAY_SITES, need: SessionNeed.None }, serveOtherAccount),
  page({ path: ENROL_PATH, sites: GATEWAY_SITES, need: SessionNeed.UnlessSetupKey }, serveEnrolPage),
  form({ path: ENROL_PATH, sites: GATEWAY_SITES, need: SessionNeed.UnlessSetupKey }, serveEnrol),
  page({ path: AUTHORIZE_PATH, ...AGENT_SIGN_IN }, signedIn(serveSignInChoice)),
  signedInForm({ path: AUTHORIZE_PATH, ...AGENT_SIGN_IN }, serveStartSignIn),
  page({ path: AUTHORIZE_WAIT_PATH, ...AGENT_SIGN_IN }, signedIn(serveApprovalPage)),
  signedInForm({ path: AUTHORIZE_WAIT_PATH, ...AGENT_SIGN_IN }, serveApprovalAction),
  command({ path: ApiPath.CheckApproval, ...AGENT_SIGN_IN }, parseApprovalCheck, serveApprovalCheck),
  page({ path: LINK_PATH, sites: GATEWAY_SITES, need: SessionNeed.Dashboard }, signedIn(serveLinkPage)),
  signedInForm({ path: LINK_PATH, sites: GATEWAY_SITES, need: SessionNeed.Dashboard }, serveLink),
  page({ path: DASHBOARD_PATH, sites: DASHBOARD_SITES, need: SessionNeed.Dashboard }, signedIn(serveFirstDashboardPage)),
  ...DASHBOARD_PAGES.map((path) => page({ path, sites: DASHBOARD_SITES, need: SessionNeed.Dashboard }, signedIn(serveDashboard))),
  page({ path: DELETE_ACCOUNT_PATH, sites: DASHBOARD_SITES, need: SessionNeed.Dashboard }, signedIn(serveDeleteAccountPage)),
  page({ path: DEVICES_PATH, sites: ANY_SITE, need: SessionNeed.None }, serveAgentsOnDashboard),
  read({ path: ApiPath.Overview, ...DASHBOARD_API }, serveOverview),
  read({ path: ApiPath.PhoneConnections, ...DASHBOARD_API }, servePhoneConnections),
  read({ path: ApiPath.PhoneActivity, ...DASHBOARD_API }, servePhoneActivity),
  read({ path: ApiPath.PhoneHistory, ...DASHBOARD_API }, servePhoneHistory),
  read({ path: ApiPath.Plans, ...DASHBOARD_API }, servePlans),
  command({ path: ApiPath.Pause, ...DASHBOARD_API }, parsePauseRequest, servePause),
  command({ path: ApiPath.DisconnectAgents, ...DASHBOARD_API }, parseDisconnectAgentsRequest, serveDisconnectAgents),
  command({ path: ApiPath.SignOutAgentSignIn, ...DASHBOARD_API }, parseSignOutAgentSignInRequest, serveSignOutAgentSignIn),
  command({ path: ApiPath.RemoveAgentPhone, ...DASHBOARD_API }, parseRemoveAgentPhoneRequest, serveRemoveAgentPhone),
  command({ path: ApiPath.RenameAgentPhone, ...DASHBOARD_API }, parseRenameAgentPhoneRequest, serveRenameAgentPhone),
  signedInForm({ path: ApiPath.AddAgentPhone, ...DASHBOARD_API }, serveAddAgentPhone),
  command({ path: ApiPath.DisconnectConnection, ...DASHBOARD_API }, parseDisconnectConnectionRequest, serveDisconnectConnection),
  command({ path: ApiPath.DisconnectPhone, ...DASHBOARD_API }, parsePhoneRequest, serveDisconnectPhone),
  command({ path: ApiPath.ClearPhone, ...DASHBOARD_API }, parseClearPhoneRequest, serveClearPhone),
  command({ path: ApiPath.UpdatePhone, ...DASHBOARD_API }, parseUpdatePhoneRequest, serveUpdatePhone),
  command({ path: ApiPath.UnlinkPhone, ...DASHBOARD_API }, parsePhoneRequest, serveUnlinkPhone),
  command({ path: ApiPath.LinkPhone, ...DASHBOARD_API }, parseLinkPhoneRequest, serveLinkPhone),
  command({ path: ApiPath.RevokeAppleSignIn, sites: DASHBOARD_SITES, need: SessionNeed.Dashboard }, parseRevokeAppleSignInRequest, serveRevokeAppleSignIn),
];
