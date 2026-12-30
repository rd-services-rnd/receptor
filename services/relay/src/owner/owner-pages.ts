import { AUTH_PAGE_STYLE } from "./auth-page-style.ts";
import { CLERK_APPEARANCE } from "./clerk-appearance.ts";
import { ENROL_GRANT_TTL_MINUTES } from "./enrol-grant.ts";
import type { OwnerSignIn } from "./owner-session.ts";
import { ApiPath, type RevokeAppleSignInRequest } from "../api/owner-api.ts";
import { DASHBOARD_PATH, SIGN_OUT_PATH, SIGNIN_PATH } from "../gateway/gateway-path.ts";
import { RECEPTOR_MARK } from "../shared/theme-tokens.ts";

const CLERK_JS_VERSION = "6.44.0";
const CLERK_UI_VERSION = "1.43.0";
export const SIGNED_OUT_COOKIE = "__Host-receptor-signed-out";
export const SIGNED_OUT_SECONDS = 600;
const KEY_LENGTH = 64;

export interface PageFrame {
  policy: string;
  style: string;
  styleNonce: string | null;
  referrerPolicy: "no-referrer" | "same-origin";
}

export const AUTH_FRAME: PageFrame = {
  policy: "default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'",
  style: AUTH_PAGE_STYLE,
  styleNonce: null,
  referrerPolicy: "same-origin",
};

function toClerkOrigin(signIn: OwnerSignIn): string {
  return new URL(signIn.issuer).origin;
}

const CLERK_CHALLENGE_ORIGIN = "https://challenges.cloudflare.com";
const CLERK_PROTECT_ORIGIN = "https://*.protect.clerk.com";
const CLERK_PROTECT_ANY_PORT = `${CLERK_PROTECT_ORIGIN}:*`;

export interface PageSources {
  scriptSrc: string[];
  connectSrc: string[];
  frameSrc: string[];
}

export function buildClerkSources(signIn: OwnerSignIn): PageSources {
  const clerkOrigin = toClerkOrigin(signIn);
  return {
    scriptSrc: [clerkOrigin, CLERK_CHALLENGE_ORIGIN, CLERK_PROTECT_ORIGIN],
    connectSrc: [clerkOrigin, CLERK_PROTECT_ANY_PORT],
    frameSrc: [CLERK_CHALLENGE_ORIGIN, CLERK_PROTECT_ORIGIN],
  };
}

function buildClerkUiScriptTag(signIn: OwnerSignIn, nonce: string): string {
  return `<script nonce="${nonce}" async crossorigin="anonymous" src="${escapeHtml(toClerkOrigin(signIn))}/npm/@clerk/ui@${CLERK_UI_VERSION}/dist/ui.browser.js"></script>`;
}

export function buildClerkScriptTag(signIn: OwnerSignIn, nonce: string): string {
  return `<script nonce="${nonce}" async crossorigin="anonymous" data-clerk-publishable-key="${escapeHtml(signIn.publishableKey)}" src="${escapeHtml(toClerkOrigin(signIn))}/npm/@clerk/clerk-js@${CLERK_JS_VERSION}/dist/clerk.browser.js"></script>`;
}

const SIGN_IN_TITLE = "Sign in or sign up";

export function buildSignInPage(signIn: OwnerSignIn, next: string, nonce: string): Response {
  const script = `window.addEventListener("load", async () => {
  const clerk = window.Clerk;
  const status = document.getElementById("sign-in-status");
  const failure = document.getElementById("sign-in-failure");
  const loadFailure = document.getElementById("sign-in-load-failure");
  const statusText = document.getElementById("sign-in-status-text");
  const mount = document.getElementById("sign-in");
  const returnUrl = location.pathname + location.search;
  let isContinuing = false;
  const go = async () => {
    if (isContinuing) return;
    isContinuing = true;
    failure.hidden = true;
    statusText.textContent = "Opening Receptor…";
    status.hidden = false;
    mount.hidden = true;
    try {
      const token = await clerk.session?.getToken();
      if (!token) throw new Error("No sign-in token");
      document.getElementById("sign-in-token").value = token;
      document.getElementById("sign-in-form").submit();
    } catch {
      console.warn("Sign-in session token unavailable");
      isContinuing = false;
      status.hidden = true;
      failure.hidden = false;
      mount.hidden = false;
    }
  };
  async function loadSignIn() {
    statusText.textContent = "Loading sign-in…";
    status.hidden = false;
    loadFailure.hidden = true;
    mount.hidden = true;
    try {
      if (!clerk) throw new Error("Sign-in unavailable");
      await clerk.load({ signInUrl: returnUrl, ui: { ClerkUI: window.__internal_ClerkUICtor } });
      if (document.cookie.includes(${toScriptString(SIGNED_OUT_COOKIE)})) {
        if (clerk.user) await clerk.signOut({ redirectUrl: location.href });
        document.cookie = "${SIGNED_OUT_COOKIE}=; Path=/; Max-Age=0; Secure; SameSite=Lax";
      }
      if (clerk.user) return go();
      clerk.mountSignIn(mount, { forceRedirectUrl: returnUrl, signUpForceRedirectUrl: returnUrl, appearance: ${toScriptString(CLERK_APPEARANCE)} });
      clerk.addListener(({ user }) => { if (user) go(); });
      status.hidden = true;
      mount.hidden = false;
    } catch {
      console.warn("Sign-in load failed");
      status.hidden = true;
      loadFailure.hidden = false;
    }
  }
  document.getElementById("sign-in-retry").addEventListener("click", go);
  document.getElementById("sign-in-load-retry").addEventListener("click", () => location.reload());
  await loadSignIn();
});`;
  const body = `<h1>${SIGN_IN_TITLE}</h1>
<div id="sign-in-status" class="status-row" role="status"><span class="spinner" aria-hidden="true"></span><span id="sign-in-status-text">Loading sign-in…</span></div>
<div id="sign-in-load-failure" role="alert" hidden><p class="lead">Couldn't load sign-in.</p><div class="actions"><button id="sign-in-load-retry" class="btn primary" type="button">Try again</button></div></div>
<div id="sign-in-failure" role="alert" hidden><p class="lead">Couldn't continue.</p><div class="actions"><button id="sign-in-retry" class="btn primary" type="button">Try again</button></div></div>
<div id="sign-in" hidden></div>
<form id="sign-in-form" method="post" action="${SIGNIN_PATH}" hidden><input type="hidden" name="next" value="${escapeHtml(next)}"><input id="sign-in-token" type="hidden" name="token"></form>
<script nonce="${nonce}">${script}</script>
${buildClerkUiScriptTag(signIn, nonce)}
${buildClerkScriptTag(signIn, nonce)}`;
  return buildAuthPage(200, SIGN_IN_TITLE, body, { ...AUTH_FRAME, policy: buildClerkPagePolicy(signIn, nonce) });
}

export function buildClerkPagePolicy(signIn: OwnerSignIn, nonce: string): string {
  const clerk = buildClerkSources(signIn);
  return [
    "default-src 'none'",
    ["script-src", `'nonce-${nonce}'`, ...clerk.scriptSrc].join(" "),
    ["connect-src", ...clerk.connectSrc].join(" "),
    "img-src https://img.clerk.com data:",
    "style-src 'unsafe-inline'",
    ["frame-src", ...clerk.frameSrc].join(" "),
    "worker-src 'self' blob:",
    "form-action 'self'",
    "frame-ancestors 'none'",
    "base-uri 'none'",
  ].join("; ");
}

const KEY_FORM_TEXT = {
  key: { title: "Sign in", label: "Owner key", button: "Sign in" },
  none: { title: "Sign in", label: "Setup key", button: "Continue" },
  setup: { title: "Add this phone", label: "Setup key", button: "Continue" },
};

export function buildKeyForm(action: string, use: keyof typeof KEY_FORM_TEXT, isRefused: boolean): Response {
  const { title, label, button } = KEY_FORM_TEXT[use];
  const retry = isRefused ? '<p class="lead" role="alert">Check the key and try again.</p>' : "";
  return buildAuthPage(isRefused ? 403 : 200, title, `<h1>${title}</h1>${retry}
<form method="post" action="${escapeHtml(action)}">
<label class="field"><span class="field-label">${label}</span><input class="code-input" type="password" name="key" required autocomplete="off" maxlength="${KEY_LENGTH}"></label>
<button class="btn primary" type="submit">${button}</button></form>`);
}

const REVOKE_APPLE_BODY = JSON.stringify({ isDeletingAccount: true } satisfies RevokeAppleSignInRequest);

export function buildDeleteAccountPage(signIn: OwnerSignIn, accountId: string, accountLabel: string | null, signInUrl: string, nonce: string): Response {
  const script = `window.addEventListener("load", async () => {
  const status = document.getElementById("delete-status");
  const button = document.getElementById("delete-account");
  const clerk = window.Clerk;
  try {
    await clerk.load();
  } catch {
    console.warn("Sign-in load failed");
    status.textContent = "Couldn't load your sign-in. Reload the page to try again.";
    return;
  }
  if (clerk.user?.id !== ${toScriptString(accountId)}) return location.replace(${toScriptString(signInUrl)});
  button.disabled = false;
  button.addEventListener("click", async () => {
    button.disabled = true;
    status.textContent = "Deleting your account…";
    await fetch(${toScriptString(ApiPath.RevokeAppleSignIn)}, { method: "POST", headers: { "Content-Type": "application/json" }, body: ${toScriptString(REVOKE_APPLE_BODY)} }).catch(() => console.warn("Apple sign-in removal failed"));
    try {
      await clerk.user.delete();
    } catch {
      console.warn("Account deletion failed");
      status.textContent = "Sign out and sign in again, then try deleting your account.";
      button.disabled = false;
      return;
    }
    await fetch(${toScriptString(SIGN_OUT_PATH)}, { method: "POST" }).catch(() => console.warn("Sign-out failed"));
    document.getElementById("delete-body").textContent = "Unlinking your phones may take a little while. Direct connections can still work. To stop them, open Connections on each Android phone and choose Disconnect everything.";
    document.getElementById("delete-title").textContent = "Account deleted";
  });
});`;
  const body = `<h1 id="delete-title">Delete account</h1><div id="delete-body"><p class="lead">${escapeHtml(accountLabel ?? "Your account")} will be deleted. You can't undo this.</p>
<p class="lead">This ends access through your Receptor address. Direct connections can still work.</p>
<p class="lead">To stop all agents first, open Receptor on each Android phone. Tap See all beside Agents, then Disconnect everything.</p>
<div class="actions"><button id="delete-account" class="btn primary" type="button" disabled>Delete account</button><a class="btn" href="${DASHBOARD_PATH}">Cancel</a></div><p id="delete-status" role="status"></p></div>
<script nonce="${nonce}">${script}</script>
${buildClerkScriptTag(signIn, nonce)}`;
  return buildAuthPage(200, "Delete account", body, { ...AUTH_FRAME, policy: buildClerkPagePolicy(signIn, nonce).replace("connect-src", "connect-src 'self'") });
}

export function buildEnrolPage(appAddress: string): Response {
  return buildAuthPage(200, "Signed in", `<h1>Signed in</h1>
<p class="lead">This link works once and expires in ${ENROL_GRANT_TTL_MINUTES} minutes.</p>
<div class="actions"><a class="btn primary" href="${escapeHtml(appAddress)}">Open Receptor</a></div>`);
}

export function buildMessagePage(status: number, title: string, text: string, action?: { href: string; label: string }): Response {
  const description = text ? `<p class="lead">${escapeHtml(text)}</p>` : "";
  const link = action ? `<div class="actions"><a class="btn primary" href="${escapeHtml(action.href)}">${escapeHtml(action.label)}</a></div>` : "";
  return buildAuthPage(status, title, `<h1>${escapeHtml(title)}</h1>${description}${link}`);
}

export function buildAuthPage(status: number, title: string, cardBody: string, frame: PageFrame = AUTH_FRAME): Response {
  const body = `<main class="card"><div class="brand">${RECEPTOR_MARK}<span>Receptor</span></div>${cardBody}</main>`;
  return buildPage(status, title, body, frame);
}

export function buildPage(status: number, title: string, body: string, frame: PageFrame = AUTH_FRAME): Response {
  const styleTag = frame.styleNonce === null ? "<style>" : `<style nonce="${frame.styleNonce}">`;
  const html = `<!doctype html><html lang="en-GB"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${escapeHtml(title)} · Receptor</title>${styleTag}${frame.style}</style></head><body>${body}</body></html>`;
  return new Response(html, {
    status,
    headers: {
      "Content-Type": "text/html; charset=utf-8",
      "Cache-Control": "no-store",
      "Content-Security-Policy": frame.policy,
      "Referrer-Policy": frame.referrerPolicy,
      "X-Content-Type-Options": "nosniff",
    },
  });
}

export function toScriptString(value: unknown): string {
  return JSON.stringify(value).replace(/</g, "\\u003c");
}

export function escapeHtml(text: string): string {
  return text.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");
}
