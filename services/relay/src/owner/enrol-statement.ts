import { STATEMENT_LABEL, signStatement } from "./narrow-command.ts";

const ENROL_STATEMENT_PURPOSE = "enrol";

export function buildEnrolStatement(challenge: string, grant: string, account: string): Uint8Array {
  const fields = [challenge, grant, account];
  if (fields.some((field) => field.includes("\n"))) throw new Error("Enrol statement fields must be one line each");
  return new TextEncoder().encode([STATEMENT_LABEL, ENROL_STATEMENT_PURPOSE, ...fields].join("\n"));
}

export function signEnrolStatement(key: CryptoKey, challenge: string, grant: string, account: string): Promise<string> {
  return signStatement(key, buildEnrolStatement(challenge, grant, account));
}
