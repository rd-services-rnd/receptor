import { AUTH_HEADERS, expectedAuthPage } from "../support/expected-auth-page.ts";

export type SurfaceAnswer = [status: number, headers: string[][], body: string];

const answers = {
  notFound: [404, [["content-type", "text/plain;charset=UTF-8"]], "Not found"],
  useGet: [405, [["allow", "GET"], ["content-type", "text/plain;charset=UTF-8"]], "Use GET"],
  home: [200, [["content-type", "text/plain;charset=UTF-8"]], "Receptor relay\n"],
  useGetOrPost: [405, [["allow", "GET, POST"], ["content-type", "text/plain;charset=UTF-8"]], "Use GET, POST"],
  usePost: [405, [["allow", "POST"], ["content-type", "text/plain;charset=UTF-8"]], "Use POST"],
  unknownPhone: [401, [["content-type", "text/plain;charset=UTF-8"]], "Unknown phone"],
  terms: [302, [["location", "https://receptor.sh/terms"]], ""],
  privacy: [302, [["location", "https://receptor.sh/privacy"]], ""],
  wrongOrigin: [403, AUTH_HEADERS, expectedAuthPage("Nothing changed", `<p class="lead">This request didn't come from a Receptor page. Open the page again and try once more.</p>`)],
  mcpHelp: [405, [["allow", "POST"], ["content-type", "text/plain;charset=UTF-8"]], "This address is for your AI app, not a browser.\nTo connect the app to your phone, add this address to it.\n"],
  version: [200, [["content-type", "application/json"]], JSON.stringify({
      "source": "unrecorded"
    })],
  dashboard: [302, [["cache-control", "no-store"], ["location", "/signin?next=%2F"]], ""],
  dashboardQuery: [302, [["cache-control", "no-store"], ["location", "/signin?next=%2F%3Fx%3D1"]], ""],
  signIn: [200, [
    ["cache-control", "no-store"],
    ["content-security-policy", "default-src 'none'; script-src 'nonce-' https://clerk.receptor.sh https://challenges.cloudflare.com https://*.protect.clerk.com; connect-src https://clerk.receptor.sh https://*.protect.clerk.com:*; img-src https://img.clerk.com data:; style-src 'unsafe-inline'; frame-src https://challenges.cloudflare.com https://*.protect.clerk.com; worker-src 'self' blob:; form-action 'self'; frame-ancestors 'none'; base-uri 'none'"],
    ["content-type", "text/html; charset=utf-8"],
    ["referrer-policy", "same-origin"],
    ["x-content-type-options", "nosniff"],
  ], expectedAuthPage("Sign in or sign up", `
<div id="sign-in-status" class="status-row" role="status"><span class="spinner" aria-hidden="true"></span><span id="sign-in-status-text">Loading sign-in…</span></div>
<div id="sign-in-load-failure" role="alert" hidden><p class="lead">Couldn't load sign-in.</p><div class="actions"><button id="sign-in-load-retry" class="btn primary" type="button">Try again</button></div></div>
<div id="sign-in-failure" role="alert" hidden><p class="lead">Couldn't continue.</p><div class="actions"><button id="sign-in-retry" class="btn primary" type="button">Try again</button></div></div>
<div id="sign-in" hidden></div>
<form id="sign-in-form" method="post" action="/signin" hidden><input type="hidden" name="next" value="/"><input id="sign-in-token" type="hidden" name="token"></form>
<script nonce="">window.addEventListener("load", async () => {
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
      if (document.cookie.includes("__Host-receptor-signed-out")) {
        if (clerk.user) await clerk.signOut({ redirectUrl: location.href });
        document.cookie = "__Host-receptor-signed-out=; Path=/; Max-Age=0; Secure; SameSite=Lax";
      }
      if (clerk.user) return go();
      clerk.mountSignIn(mount, { forceRedirectUrl: returnUrl, signUpForceRedirectUrl: returnUrl, appearance: {"variables":{"colorPrimary":"var(--ink)","colorPrimaryForeground":"var(--on-ink)","colorBackground":"var(--surface)","colorForeground":"var(--text)","colorMutedForeground":"var(--text2)","colorNeutral":"var(--text)","colorInput":"var(--bg)","colorInputForeground":"var(--text)","colorDanger":"var(--danger)","colorSuccess":"var(--ok)","colorWarning":"var(--ask)","fontFamily":"inherit"},"elements":{"rootBox":{"width":"100%"},"cardBox":{"border":"none","borderRadius":0,"boxShadow":"none","background":"none","overflow":"visible","width":"100%","maxWidth":"100%","&.cl-signIn-start .cl-header":{"display":"none"}},"card":{"border":"none","borderRadius":0,"boxShadow":"none","background":"none","overflow":"visible","margin":0,"padding":"10px 0 0"},"footer":{"border":"none","borderRadius":0,"boxShadow":"none","background":"none","overflow":"visible"}}} });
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
});</script>
<script nonce="" async crossorigin="anonymous" src="https://clerk.receptor.sh/npm/@clerk/ui@1.43.0/dist/ui.browser.js"></script>
<script nonce="" async crossorigin="anonymous" data-clerk-publishable-key="pk_live_Y2xlcmsucmVjZXB0b3Iuc2gk" src="https://clerk.receptor.sh/npm/@clerk/clerk-js@6.44.0/dist/clerk.browser.js"></script>`)],
  incompleteSignIn: [400, AUTH_HEADERS, expectedAuthPage("Can't sign in", `<p class="lead">This sign-in link is incomplete. Start again from the app or page that sent you here.</p>`)],
  link: [302, [["cache-control", "no-store"], ["location", "/signin?next=%2Flink"]], ""],
  invalidToken: [401, [["content-type", "application/json"], ["www-authenticate", "Bearer error=\"invalid_token\", resource_metadata=\"https://mcp.receptor.sh/.well-known/oauth-protected-resource/mcp\""]], JSON.stringify({
      "error": "invalid_token",
      "error_description": "This token isn't for a phone on this address"
    })],
  authorise: [302, [["cache-control", "no-store"], ["location", "/signin?next=%2Fauthorize"]], ""],
  invalidRedirect: [400, [["cache-control", "no-store"], ["content-type", "application/json"]], JSON.stringify({
      "error": "invalid_redirect_uri",
      "error_description": "redirect_uris must list 1 to 10 addresses"
    })],
  invalidGrant: [400, [["cache-control", "no-store"], ["content-type", "application/json"]], JSON.stringify({
      "error": "invalid_grant",
      "error_description": "This code or token isn't for a phone on this address"
    })],
  server: [200, [["cache-control", "public, max-age=300"], ["content-type", "application/json"]], JSON.stringify({
      "issuer": "https://mcp.receptor.sh",
      "authorization_endpoint": "https://mcp.receptor.sh/authorize",
      "token_endpoint": "https://mcp.receptor.sh/token",
      "registration_endpoint": "https://mcp.receptor.sh/register",
      "response_types_supported": [
        "code"
      ],
      "grant_types_supported": [
        "authorization_code",
        "refresh_token"
      ],
      "code_challenge_methods_supported": [
        "S256"
      ],
      "token_endpoint_auth_methods_supported": [
        "none"
      ],
      "client_id_metadata_document_supported": true,
      "authorization_response_iss_parameter_supported": true
    })],
  resource: [200, [["cache-control", "public, max-age=300"], ["content-type", "application/json"]], JSON.stringify({
      "resource": "https://mcp.receptor.sh/mcp",
      "authorization_servers": [
        "https://mcp.receptor.sh"
      ],
      "bearer_methods_supported": [
        "header"
      ],
      "resource_name": "Receptor"
    })],
  badEnrolment: [400, [["content-type", "application/json"]], JSON.stringify({
      "error": "bad_enrolment"
    })],
} satisfies Record<string, SurfaceAnswer>;

function pricingAnswer(sourceUrl: string): SurfaceAnswer {
  return [200, [
    ["cache-control", "no-store"],
    ["content-security-policy", "default-src 'none'; style-src 'nonce-'; form-action 'none'; frame-ancestors 'none'; base-uri 'none'"],
    ["content-type", "text/html; charset=utf-8"],
    ["referrer-policy", "no-referrer"],
    ["x-content-type-options", "nosniff"],
  ], `<!doctype html><html lang="en-GB"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Pricing · Receptor</title><style nonce="">body{font:16px/1.5 system-ui,sans-serif;max-width:44rem;margin:2rem auto;padding:0 1rem;color:#222;background:#fafafa}
h1{font-size:1.6rem}h2{font-size:1.15rem;margin-top:1.6rem}nav{margin:2rem 0 1rem;color:#555}a{color:inherit}
.draft{border:1px solid #b60;border-radius:.4rem;padding:.6rem .8rem}
button{font:inherit;padding:.3rem .9rem;border:1px solid #888;border-radius:.4rem;background:transparent;color:inherit;cursor:pointer}
.plan{border-top:1px solid #ddd}
@media(prefers-color-scheme:dark){body{color:#eee;background:#111}nav{color:#aaa}.plan{border-color:#333}}.plan{margin-top:1rem}.plan h3{font-size:1em;margin:1rem 0 .25rem}button:disabled{cursor:default;opacity:.6}</style></head><body><h1>Pricing</h1>
<h2>Free</h2>
<p>Free, under fair use: 500 calls a day and 1 GB of data a month for each account.</p>
<p>Over a limit, agents are asked to try again after it resets. Days and months are counted in UTC.</p>
<section id="plan-section" class="plan"><h2>Paid plans</h2><h3>Plus</h3><p>3,000 calls a day and 5 GB of data a month.</p><p>US$3.99 a month or US$39.99 a year.</p><h3>Pro</h3><p>20,000 calls a day and 25 GB of data a month.</p><p>US$12.99 a month or US$129.99 a year.</p><p>Prices include tax.</p><button id="buy" type="button" disabled>Coming soon</button><p id="checkout-status" role="status"></p></section>
<nav><a href="/pricing">Pricing</a> · <a href="/terms">Terms</a> · <a href="/privacy">Privacy</a> · <a href="${sourceUrl}">Source code</a></nav></body></html>`];
}

const gateway: Record<string, Partial<Record<string, SurfaceAnswer>>> = {
  "/": { GET: answers.dashboard },
  "/?x=1": { GET: answers.dashboardQuery },
  "/.well-known/oauth-authorization-server": { GET: answers.server },
  "/.well-known/oauth-protected-resource": { GET: answers.resource },
  "/signin?next=%2F": { GET: answers.signIn, POST: answers.wrongOrigin },
  "/signin": { GET: answers.incompleteSignIn, POST: answers.wrongOrigin },
  "/link": { GET: answers.link, POST: answers.wrongOrigin },
  "/authorize": { GET: answers.authorise, POST: answers.wrongOrigin },
  "/mcp": { POST: answers.invalidToken },
  "/register": { POST: answers.invalidRedirect },
  "/token": { POST: answers.invalidGrant },
};

export function expectedAnswer(setup: Record<string, string>, method: string, host: string, path: string): SurfaceAnswer {
  const hasKey = !!setup.GATEWAY_ROUTE_KEY;
  if (host === "api.receptorrelay.com") {
    if (path === "/" || path === "/?x=1") return answers.home;
    if (path === "/v1/version" && method === "GET") return answers.version;
    if (path === "/v1/phone" || (path === "/v1/phone/link-code" && method === "POST") || (path === "/v1/phone/agents" && method === "GET")) return answers.unknownPhone;
    if (path === "/v1/enrol" && method === "POST" && hasKey) return answers.badEnrolment;
    return answers.notFound;
  }
  if (host !== "mcp.receptor.sh" && host !== "MCP.receptor.sh:443") return answers.notFound;
  if (method === "GET" || method === "HEAD") {
    if (path === "/terms") return answers.terms;
    if (path === "/privacy") return answers.privacy;
    if (path === "/pricing" && setup.SITE_ENABLED === "true") return pricingAnswer(setup.SOURCE_REPOSITORY_URL);
  }
  const route = gateway[path];
  if (!hasKey || !route) return answers.notFound;
  if (route[method]) return route[method];
  if (path === "/mcp") return answers.mcpHelp;
  if (route.GET && route.POST) return answers.useGetOrPost;
  return route.GET ? answers.useGet : answers.usePost;
}
