import type { Env } from "../env.ts";
import { randomHex, sha256Hex } from "../shared/logic.ts";
import { saveAccountEmail } from "./account-email.ts";
import { parsePhoneLinkChoice, type PhoneLinkChoice } from "./account-phones.ts";
import { buildEnrolAppAddress, buildEnrolGrant, ENROL_GRANT_SECRET_BYTES, parseEnrolChallenge, asksInApp } from "./enrol-grant.ts";
import { signEnrolStatement } from "./enrol-statement.ts";
import { parseNarrowSigningKey } from "./narrow-command.ts";
import { listPhoneLabels } from "./owner-devices.ts";
import { buildEnrolPage, buildKeyForm, buildMessagePage } from "./owner-pages.ts";
import type { OwnerAuth } from "./owner-auth.ts";
import { isAccountFull } from "./owner-phone.ts";
import type { OwnerRequest } from "./owner-request.ts";
import type { OwnerSession } from "./owner-session.ts";
import { isOwnerKey } from "./owner-sign-in.ts";
import { buildAccountFullPage, buildEnrolFormPage, buildEnrolPageForAskingApp, LINK_CHOICE_FIELD } from "./phone-choice-pages.ts";

type EnrolCall = OwnerRequest & { session: OwnerSession | null };

export async function serveEnrolPage({ url, env, auth, session }: EnrolCall): Promise<Response> {
  if (parseEnrolChallenge(url.searchParams.get("challenge")) === null) return buildIncompletePage();
  if (auth.kind === "none") return buildKeyForm(url.pathname + url.search, "setup", false);
  const account = session!;
  const phones = await env.OWNER.get(env.OWNER.idFromName(account.accountId)).listPhones();
  const buildPage = asksInApp(url.searchParams) ? buildEnrolPageForAskingApp : buildEnrolFormPage;
  return buildPage(url.pathname + url.search, { label: account.accountLabel, canChange: auth.kind === "clerk" }, await listPhoneLabels(env, account.accountId, phones));
}

export async function serveEnrol({ url, env, auth, session }: EnrolCall, form: URLSearchParams): Promise<Response> {
  const challenge = parseEnrolChallenge(url.searchParams.get("challenge"));
  if (challenge === null) return buildIncompletePage();
  if (auth.kind === "none") {
    if (!await isOwnerKey(auth.key.hash, form)) return buildKeyForm(url.pathname + url.search, "setup", true);
    return createGrant(env, auth, auth.key.owner, challenge, { kind: "add" }, url);
  }
  const linkChoice = parsePhoneLinkChoice(form.get(LINK_CHOICE_FIELD));
  if (linkChoice === null || !form.has(LINK_CHOICE_FIELD)) return buildIncompletePage();
  return createGrant(env, auth, session!, challenge, linkChoice, url);
}

async function createGrant(env: Env, auth: OwnerAuth, account: OwnerSession, challenge: string, linkChoice: PhoneLinkChoice, url: URL): Promise<Response> {
  const { accountId, accountLabel } = account;
  if (accountLabel === null) return buildRefusal("Enrol refused: session has no account email");
  const signing = await parseNarrowSigningKey(env);
  if (signing.kind !== "key") return buildRefusal("Enrol refused: no relay signing key");
  const owner = env.OWNER.get(env.OWNER.idFromName(accountId));
  if (isAccountFull(await owner.listPhones(), linkChoice)) return buildAccountFullPage(409, url.pathname + url.search);
  const secret = randomHex(ENROL_GRANT_SECRET_BYTES);
  const grant = buildEnrolGrant(accountId, secret);
  const signature = await signEnrolStatement(signing.key, challenge, grant, accountLabel);
  await saveAccountEmail(env, auth, account);
  await owner.createEnrolGrant(await sha256Hex(secret), challenge, Date.now(), linkChoice);
  return buildEnrolPage(buildEnrolAppAddress(grant, accountLabel, signature));
}

function buildIncompletePage(): Response {
  return buildMessagePage(400, "Can't add this phone", "This sign-in link is incomplete. Start again in Receptor.");
}

function buildRefusal(logLine: string): Response {
  console.warn(logLine);
  return buildMessagePage(503, "Can't add this phone yet", "Try again later.");
}
