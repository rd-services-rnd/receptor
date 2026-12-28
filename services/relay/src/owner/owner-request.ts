import type { Env } from "../env.ts";
import type { OwnerAuth } from "./owner-auth.ts";
import type { RelaySession } from "./relay-session.ts";

export interface OwnerRequest {
  req: Request;
  url: URL;
  env: Env;
  origin: string;
  routeKey: string;
  auth: OwnerAuth;
  isPage: (pathname: string) => boolean;
}

export interface SignedInRequest extends OwnerRequest {
  session: RelaySession;
}
