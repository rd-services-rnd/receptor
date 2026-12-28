import { AUTHORIZE_PATH, DISCOVERY_DOCUMENTS, DiscoveryDocument, buildResourcePath, findResourceMcpPath, REGISTER_PATH, TOKEN_PATH } from "./gateway-path.ts";

export function buildDiscoveryDocument(pathname: string, origin: string): Record<string, unknown> {
  return DISCOVERY_DOCUMENTS[pathname] === DiscoveryDocument.Resource ? buildProtectedResource(origin, findResourceMcpPath(pathname)) : buildAuthorizationServer(origin);
}

export function buildResourceChallenge(origin: string, mcpPath: string): string {
  return `Bearer error="invalid_token", resource_metadata="${origin}${buildResourcePath(mcpPath)}"`;
}

function buildProtectedResource(origin: string, mcpPath: string): Record<string, unknown> {
  return {
    resource: `${origin}${mcpPath}`,
    authorization_servers: [origin],
    bearer_methods_supported: ["header"],
    resource_name: "Receptor",
  };
}

function buildAuthorizationServer(origin: string): Record<string, unknown> {
  return {
    issuer: origin,
    authorization_endpoint: `${origin}${AUTHORIZE_PATH}`,
    token_endpoint: `${origin}${TOKEN_PATH}`,
    registration_endpoint: `${origin}${REGISTER_PATH}`,
    response_types_supported: ["code"],
    grant_types_supported: ["authorization_code", "refresh_token"],
    code_challenge_methods_supported: ["S256"],
    token_endpoint_auth_methods_supported: ["none"],
    client_id_metadata_document_supported: true,
    authorization_response_iss_parameter_supported: true,
  };
}
