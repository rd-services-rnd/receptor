import { CLIENTS_PATH } from "./client-document.ts";

export enum GatewayPath {
  Mcp = "mcp",
  Token = "token",
  Register = "register",
  Client = "client",
  Discovery = "discovery",
  Download = "download",
  UploadPage = "upload-page",
  Upload = "upload",
}

export enum GatewaySite {
  Gateway = "gateway",
  Dashboard = "dashboard",
  GatewayAndDashboard = "gateway-and-dashboard",
}

export const MCP_PATH = "/mcp";
export const NAMED_TOOLS_PATH = "/tools/mcp";
export const MCP_PATHS: readonly string[] = [MCP_PATH, NAMED_TOOLS_PATH];
export const TOKEN_PATH = "/token";
export const REGISTER_PATH = "/register";
export const AUTHORIZE_PATH = "/authorize";
export const AUTHORIZE_WAIT_PATH = "/authorize/wait";
export const SIGNIN_PATH = "/signin";
export const LINK_PATH = "/link";
export const ACTIVITY_PATH = "/activity";
export const DASHBOARD_PATH = "/";
export const NARROW_PATH = "/narrow";
export const DEVICES_PATH = "/devices";
export const HEALTH_PATH = "/health";
export const ENROL_PATH = "/enrol";
export const SIGN_OUT_PATH = "/signout";
export const OTHER_ACCOUNT_PATH = "/other-account";
export const DELETE_ACCOUNT_PATH = "/delete-account";
export const OWNER_PHONE_PARAM = "phone";

export const DOWNLOAD_PATH_PREFIX = "/f/";
export const UPLOAD_PATH_PREFIX = "/u/";

const PROTECTED_RESOURCE_PREFIX = "/.well-known/oauth-protected-resource";

export enum DiscoveryDocument {
  Resource = "resource",
  Server = "server",
}

export const DISCOVERY_DOCUMENTS: Record<string, DiscoveryDocument> = {
  [PROTECTED_RESOURCE_PREFIX]: DiscoveryDocument.Resource,
  [buildResourcePath(MCP_PATH)]: DiscoveryDocument.Resource,
  [buildResourcePath(NAMED_TOOLS_PATH)]: DiscoveryDocument.Resource,
  "/.well-known/oauth-authorization-server": DiscoveryDocument.Server,
  "/.well-known/oauth-authorization-server/mcp": DiscoveryDocument.Server,
  "/.well-known/oauth-authorization-server/tools/mcp": DiscoveryDocument.Server,
  "/.well-known/openid-configuration": DiscoveryDocument.Server,
};

export function buildResourcePath(mcpPath: string): string {
  return PROTECTED_RESOURCE_PREFIX + mcpPath;
}

export function findResourceMcpPath(pathname: string): string {
  return MCP_PATHS.find((path) => pathname === buildResourcePath(path)) ?? MCP_PATH;
}

export function isMcpResource(resource: string | null, origin: string): boolean {
  return MCP_PATHS.some((path) => resource === origin + path);
}

export type GatewayPathInput = { kind: "path"; path: GatewayPath } | { kind: "wrong-method"; allow: string } | { kind: "missing" };

const EXACT: Record<string, [string, GatewayPath][]> = {
  [MCP_PATH]: [["POST", GatewayPath.Mcp]],
  [NAMED_TOOLS_PATH]: [["POST", GatewayPath.Mcp]],
  [TOKEN_PATH]: [["POST", GatewayPath.Token]],
  [REGISTER_PATH]: [["POST", GatewayPath.Register]],
};

const FILE_UPLOAD_METHODS: [string, GatewayPath][] = [["GET", GatewayPath.UploadPage], ["POST", GatewayPath.Upload], ["PUT", GatewayPath.Upload]];

export function parseGatewayPath(method: string, pathname: string, site: GatewaySite): GatewayPathInput {
  if (site === GatewaySite.Dashboard) return { kind: "missing" };
  const choices = EXACT[pathname]
    ?? (pathname.startsWith(CLIENTS_PATH) ? [["GET", GatewayPath.Client]] as [string, GatewayPath][] : null)
    ?? (pathname in DISCOVERY_DOCUMENTS ? [["GET", GatewayPath.Discovery]] as [string, GatewayPath][] : null)
    ?? (pathname.startsWith(DOWNLOAD_PATH_PREFIX) ? [["GET", GatewayPath.Download]] as [string, GatewayPath][] : null)
    ?? (pathname.startsWith(UPLOAD_PATH_PREFIX) ? FILE_UPLOAD_METHODS : null)
    ?? [];
  if (choices.length === 0) return { kind: "missing" };
  const match = choices.find(([m]) => m === method);
  return match ? { kind: "path", path: match[1] } : { kind: "wrong-method", allow: choices.map(([m]) => m).join(", ") };
}

const MCP_IN_BROWSER_TEXT = "This address is for your AI app, not a browser.\nTo connect the app to your phone, add this address to it.\n";

export function buildWrongMethodReply(pathname: string, allow: string): Response {
  return new Response(MCP_PATHS.includes(pathname) ? MCP_IN_BROWSER_TEXT : `Use ${allow}`, { status: 405, headers: { Allow: allow } });
}
