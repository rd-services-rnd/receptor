export const GATEWAY_HOST = "mcp.receptor.localhost";
export const GATEWAY = `https://${GATEWAY_HOST}`;
export const ZONE = "relay.localhost";
export const CONTROL = `https://api.${ZONE}`;
export const CLERK = "https://clerk.receptor.localhost";
export const CLAUDE = "https://claude.agent.localhost/client";
export const AGENT_APP = "https://app.agent.localhost";
export const AGENT_CALLBACK = `${AGENT_APP}/callback`;
export const TEST_CONTROL_HOST = "test-control.localhost";
export const TEST_CONTROL = `https://${TEST_CONTROL_HOST}`;

export function isTestHost(hostname: string): boolean {
  return hostname === "localhost" || hostname.endsWith(".localhost");
}
