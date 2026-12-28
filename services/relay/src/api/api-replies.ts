import { buildJsonReply, NO_STORE } from "../shared/json-reply.ts";
import { ApiError, type ApiFailure } from "./owner-api.ts";

const FAILURE_STATUS: Record<ApiError, number> = {
  [ApiError.SignedOut]: 401,
  [ApiError.UnreadableRequest]: 400,
  [ApiError.UnknownPhone]: 404,
  [ApiError.UnknownAgent]: 404,
  [ApiError.UnknownAgentPhone]: 404,
  [ApiError.UnknownSignIn]: 404,
  [ApiError.NotSetUp]: 503,
};

export function buildFailureReply(error: ApiError): Response {
  return buildJsonReply({ error } satisfies ApiFailure, FAILURE_STATUS[error], NO_STORE);
}
