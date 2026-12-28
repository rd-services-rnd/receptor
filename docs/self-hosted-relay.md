# Run your own Receptor server

Receptor normally passes requests to your phone through our server, which can read them. You can run the same server in your own [Cloudflare](https://developers.cloudflare.com/workers/) account instead. Then only you and Cloudflare can.

We strongly encourage it. Running Receptor yourself, or from your own [fork](https://docs.github.com/en/pull-requests/collaborating-with-pull-requests/working-with-forks/fork-a-repo), is the way to get the most privacy, because we're no longer in the middle. The company behind your AI app still receives whatever the AI reads.

This works on Android. An iPhone can't use your own server yet. iPhones put apps to sleep, and Apple only lets an app's own developer wake it, so our server has to do that. We're working on a solution.

If your AI app runs on your own computer, [Tailscale](https://tailscale.com/docs/concepts/what-is-tailscale) is simpler and more private. Your computer talks straight to your phone and there's no server to run. Follow the [Tailscale steps](https://docs.receptor.sh/android-mcp#tailscale) instead of this page. AI apps that run in the cloud, such as Claude and ChatGPT on the web, need a server like the one below.

## Ask an AI to set it up

Copy this into an AI that can run commands on your computer, such as Claude Code or Codex. It works out which of the two setups you need and takes you through it.

```text
Help me connect an AI app to my Android phone with Receptor, without using Receptor's own server. Receptor is an app that lets an AI use a phone.

First ask me whether my phone is Android, whether Receptor is installed on it, and which AI app I want to connect. If it's an iPhone, stop there. Tell me it can only use Receptor's own server for now, because iPhones put apps to sleep and only that server can wake the app, and that the Receptor team is working on a solution. If Receptor isn't installed, use https://github.com/rd-services-rnd/receptor/blob/main/docs/install.md

Then pick the setup that fits my AI app:
- If it runs on my own computer, like Claude Code, use Tailscale, a private network between my own devices. Help me install it on both if I don't have it. Then follow https://docs.receptor.sh/android-mcp#tailscale
- If it runs in the cloud, like Claude or ChatGPT on the web, set up my own Receptor server in my Cloudflare account. Follow https://github.com/rd-services-rnd/receptor/blob/main/docs/self-hosted-relay.md

Read the guide before you start, and check that my AI app and plan let me add my own MCP server: https://docs.receptor.sh/connections

Take one step at a time, run the commands for me where you can, and tell me exactly what to tap on my phone. Before you deploy anything, show me the Cloudflare account and the Worker name, and wait for my yes.

The setup script saves secret keys in the .receptor folder in my home folder. Don't open, print or copy those files. When I need a key, tell me which file it's in and I'll open it myself.

At the end, have me ask my AI app to run "receptor status" on my phone to check that it works. Then tell me who can still read what it asks and what my phone answers.
```

## Or set it up yourself

You need a Cloudflare account, [Node.js](https://nodejs.org) 22, a copy of this repository and some experience with a command line. Get the copy with `git clone https://github.com/rd-services-rnd/receptor`, or from your fork. You don't need a Receptor account. The setup script can show a QR code for your phone if you install `qrcode-terminal`. Otherwise you paste a link.

This page calls the AI app you connect an *agent*.

Before you start, check that your AI app lets you add your own MCP server, because some plans don't. [Connect your AI app](https://docs.receptor.sh/connections) shows where to look in Claude and ChatGPT.

## Create the Worker

[![Deploy to Cloudflare](https://deploy.workers.cloudflare.com/button)](https://deploy.workers.cloudflare.com/?url=https://github.com/rd-services-rnd/receptor)

Choose a new Worker name. The button uses the public repository, including the protocol files at its root. The Worker refuses connections until you add the settings below. You can skip the button if you already know your workers.dev subdomain. It's on the **Workers & Pages** page of the Cloudflare dashboard.

## Set up one server

From the repository root, replace the placeholders with the name and subdomain shown by Cloudflare. Use just the hostname, without a path or port. If you don't want a web dashboard, read [Choose phones without a dashboard](#choose-phones-without-a-dashboard) first, because the setup command is slightly different.

```sh
host='<worker>.<subdomain>.workers.dev'
node tools/setup-relay.mjs "$host"
cd services/relay
npm ci
npx wrangler login
npx wrangler deploy --name '<worker>' --secrets-file "$HOME/.receptor/$host/bindings.json"
```

The last command deploys to your Cloudflare account. Check the account and Worker name first. Keep the folder under `~/.receptor` private and backed up. Reuse the same bindings for updates. The script refuses to overwrite an existing folder. Losing the signing key means adding the server again on every phone. Never commit the bindings or paste them into an issue.

## Connect the phone

Whoever runs the server can read requests and replies. If you're changing servers, remove the phone from its current server first. Agents using that address will lose access.

To do this, tap **See all** beside **Agents** on the home screen. Under **How they reach it**, tap **Receptor address** or **Your own Receptor server**. Tap **Manage this address**, then **Remove this phone** and confirm.

1. On the Receptor sign-in screen, tap **Other ways to connect**, then **Your own Receptor server**. You can also find **Other ways to connect** in **Connections** under **How they reach it**.
2. Scan the code or paste the link from the setup output. The link contains only the hostname and public key, so you can send it to your phone any way you like.
3. Check the hostname and all six groups of letters and digits against your computer. Tap **Use this server** and confirm with your fingerprint.
4. Enter the key from `~/.receptor/<host>/owner-key` on your computer. It's long, so use a password manager that syncs to your phone rather than a message or email. You stay signed in for 12 hours. Choose **Add this phone**, then **Open Receptor**. Return to Receptor and confirm the account. Approve each new agent on the phone.

## Choose phones without a dashboard

For a new server, add `none` after the hostname in the setup command. Use the file named `setup-key` for each enrolment and to open the agent sign-in checklist. You won't have a web page to see your phones, check Activity or pause agents, so do that on the phone. The phone still approves agents. Keep the key private.

You choose which phones an agent can use when you connect it. To change them later, connect the agent again. If you'd like to add and remove phones from a web page, set the server up without `none`.

## Connect an agent

1. Add each phone to the server with the steps above.
2. In your AI app, add `https://<host>/mcp` as a remote MCP server.
3. On the sign-in page, tick the phones it may use and approve on each one with your fingerprint. If a phone is marked **Update needed**, update Receptor on it first.
4. Ask your AI app to run `receptor status` on your phone. The request should also show up under **Activity** in Receptor.

The agent's sign-in works for every phone you ticked, so treat it like a password. The server keeps a list of which agent can use which phone, and an encrypted copy of the access each phone gave.

To change the phones later, open **Agents** on the dashboard and choose the agent. If it has signed out, reconnect it first.

If you see **Reconnect**, sign in again. Without a relay, use separate connections for each phone with Tailscale, your own web address or access keys.

## Use an OpenID Connect provider

Start with a new server in key mode. Before enrolling phones, register a web app at your provider. Allow the exact callback `https://<host>/signin`, the authorisation code flow and PKCE with S256. Use a provider with HTTPS discovery and signed ID tokens.

Edit the private bindings file locally. Set `OWNER_AUTH` to `oidc`, remove `OWNER_KEY_HASH` and add the following strings.

| Setting | Value |
| --- | --- |
| `OIDC_ISSUER` | The provider’s HTTPS issuer |
| `OIDC_CLIENT_ID` | The registered client ID |
| `OIDC_CLIENT_SECRET` | For a confidential client using client_secret_post. Omit for a public client. |
| `OIDC_SUBJECTS` | A JSON array encoded as a string, for example `"[\"<subject>\"]"`. Use the exact subject IDs the provider issues to this client. |

Deploy with the same command. Each subject has a separate account. A sign-in lasts 12 hours on your server, whatever the provider’s own session does. Removing a subject from the list and redeploying blocks its existing dashboard sessions and pending enrolments. It leaves existing phone connections intact. Sign out on the dashboard and at the provider on shared computers.

## Use Clerk

Start with key setup before enrolling any phones. In the private bindings file set `OWNER_AUTH` to `clerk`, remove `OWNER_KEY_HASH` and supply `CLERK_ISSUER`, `CLERK_JWKS_URL` and `CLERK_PUBLISHABLE_KEY` for the same Clerk instance. Allow your server’s HTTPS origin. Clerk’s script loads only to sign in and to delete the account. After sign-in your server keeps its own session for 12 hours. Each signed-in account has its own phones. Hosted Receptor uses this mode.

## Back up the set key

Both setup recipes generate `DEVICE_SET_KEY`. Keep it when configuring OIDC or Clerk. It is a separate, random 32-byte secret encoded as unpadded base64url. Keep it in the private bindings file and the Worker’s secrets. Losing or replacing it requires agents to reconnect.
