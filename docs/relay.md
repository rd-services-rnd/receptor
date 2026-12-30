# The relay

This page is for people working on the server that connects AI apps to phones. For what it can see and what that means for you, read [Safety and privacy](safety.md) first.

The code is in [`services/relay`](../services/relay). It's a [Cloudflare Worker](https://developers.cloudflare.com/workers/), a small program that Cloudflare runs close to whoever calls it. Anything that has to be remembered lives in [Durable Objects](https://developers.cloudflare.com/durable-objects/), which are small stores with their own code. There's one for each phone, each account and each connected AI app.

## How a request reaches the phone

```mermaid
sequenceDiagram
  participant AI as AI app
  participant W as Relay
  participant P as Phone
  P->>W: opens a WebSocket and keeps it open
  AI->>W: POST /mcp with an access token
  W->>P: req (method, path, headers, body)
  P->>P: checks the token, the mode and the command
  P->>W: head, chunk, chunk, end
  W->>AI: the reply, streamed as it arrives
```

The phone always opens the connection, so nothing on the internet can reach it except through the relay. An Android phone keeps the [WebSocket](https://developer.mozilla.org/en-US/docs/Web/API/WebSockets_API) open. An iPhone can't stay connected in the background, so the relay asks it to wake and waits up to 20 seconds for it to connect.

An iPhone registers its notification token with `PUT /v1/phone/push-token` and can register a separate Live Activity start token with `PUT /v1/phone/activity-token`. Both use the phone bearer. Use `DELETE` on the same path to remove either token. Removing the phone clears both.

With a start token, waiting calls share one Live Activity start. If the phone stays asleep the relay sends an alert after eight seconds. If Apple refuses the token, the relay drops it and tries a silent push. Other start failures bring the alert forward. After 20 starts in an hour, or for 15 minutes after Apple throttles starts, the relay uses the same path as phones without a start token: a silent push followed by an alert after six seconds. Alerts are limited to one an hour. File links only use silent pushes.

When the owner approves an AI app on an iPhone, the phone sends `connection_awaited` with the approval's `ref` and whether it needs a card because notifications are off. The relay keeps this for ten minutes and uses it once. After that app collects its sign-in, a connected phone receives `connection_ready`. If the phone is asleep or needs a card, the relay starts a Live Activity that already says "Your AI app is connected". The app's name isn't sent to Apple. These cards never use the last ten starts of the hour, and none is sent while a call is waiting. In those cases, and for phones that never sent `connection_awaited`, the relay sends the message or a silent push instead.

The relay sets the Live Activity’s `stale-date` to the call deadline. In testing on iOS 27, the card kept its initial text for 120 seconds even though the call timed out after 20 seconds.

An Android phone that isn't connected gets reported as offline straight away. The relay doesn't queue requests for later.

## The two addresses

`/mcp` lists `exec` and `view`. `/tools/mcp` lists a named tool for each command. A sign-in at one also works at the other.

[`named-tools.json`](../services/relay/src/tools/named-tools.json) holds every named tool: what the AI app sees, and under `run` the command it stands for. `src/tools/` checks the arguments and builds the command, with every value quoted so that text from an AI app can't become a second command. The request then takes the same path as one to `/mcp`. A tool that returns a picture makes two calls, one to save the picture and one to view it.

All the named tools are always listed. If a phone doesn't have the module or feature a tool needs, the phone says so when it's called.

## Messages between the relay and the phone

These are JSON text frames. Files travel as binary frames. [`protocol/relay.json`](../protocol/relay.json) is the exact definition, and tests on both sides check against it.

| Sent by | Message | Meaning |
| --- | --- | --- |
| Relay | `req` | Here is a request. If the body is bytes, a binary frame follows. |
| Relay | `cancel` | The AI app has gone away. Stop. |
| Relay | `credit` | You can send this many more bytes. This stops a fast phone from flooding a slow reader. |
| Relay | `limit` | The account has reached a usage limit. |
| Relay | `route` | The start of the address for this phone's file links. |
| Relay | `owner` | Whether an account owns this phone, and which one. |
| Phone | `head`, `chunk`, `end` | The reply: status and headers, then the content, then done. `end` says if it was cut short. |

If a phone connects a second time, the new connection replaces the old one.

## What it stores

- For each phone: its ID, name, platform, app version, last connection time, a hash of its secret, the account that owns it and recent connection history.
- For each account: its phones, its plan and its usage counts.
- For each connected AI app: which phones it can reach, the encrypted access tokens for them, and whether a phone may have shown it other people's words.

It doesn't store or log requests, replies or files. The dashboard's Activity page asks the phone each time you open it.

## Limits

- A request body can be up to 4 MiB, uploads through a file link included.
- A request can take up to five minutes.
- Each account has a daily number of calls and a monthly amount of data, set by its plan. File links have their own limit of 500 requests a day.

## Keeping it cheap to run

A connected phone does nothing most of the time, and it should cost nothing while it does. Cloudflare can unload a Durable Object while its WebSocket stays open. That's called [hibernation](https://developers.cloudflare.com/durable-objects/best-practices/websockets/). A repeating timer inside the object would keep it awake, so `test/contracts/hibernation.test.ts` fails if someone adds one.

## Running and deploying it

[Building Receptor](building.md#relay) has the test commands, and [Run your own Receptor server](self-hosted-relay.md) covers setting one up. `wrangler.toml` is for your own server. `wrangler.production.toml` is ours, and adds the website and billing.

Our server is deployed by GitHub Actions when a change to it is merged into `main`. Nobody deploys it from their own computer.
