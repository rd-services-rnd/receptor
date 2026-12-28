import { removeUnseen } from "../shared/client-name.ts";
import { findClientDocument } from "./client-document.ts";

export interface ClientDocuments {
  origin: string;
  routeKey: string;
}

export interface AppIdentity {
  name: string | null;
  host: string | null;
}

export async function findAppIdentity(clientId: string | null, redirect: string | null, { origin, routeKey }: ClientDocuments): Promise<AppIdentity> {
  if (clientId === null || !URL.canParse(clientId)) return { name: null, host: null };
  const url = new URL(clientId);
  if (url.origin !== origin) return { name: null, host: url.hostname };
  const document = await findClientDocument(url.pathname, origin, routeKey);
  if (document === null) return { name: null, host: null };
  return { name: removeUnseen(document.client_name).trim() || null, host: findOnlyHost(redirect === null ? document.redirect_uris : [redirect]) };
}

function findOnlyHost(redirects: string[]): string | null {
  const hosts = new Set(redirects.map((redirect) => new URL(redirect).hostname));
  const [host] = hosts;
  return hosts.size === 1 && host ? host : null;
}
