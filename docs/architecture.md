# How Receptor is built

This page is for people who want to change Receptor or check how it works. If you only want to use it, start with the [README](../README.md).

## The main idea

An AI app connects to Receptor over [MCP](https://modelcontextprotocol.io/docs/getting-started/intro) and finds two tools:

- `exec` runs a command.
- `view` returns a picture, or part of a text file.

Everything the phone can do is a `receptor` command that runs through `exec`: `receptor notif list`, `receptor health read`, `receptor loc fix` and so on. `receptor help` lists them, and `receptor skill` prints a short guide for the AI.

Two tools keep the list an AI has to read short, and every request goes through one set of checks on the phone. It also means we don't have to guess what people will ask for. The AI combines small commands to do things nobody planned.

Some AI apps work better with one tool for each action, each marked as reading or changing something. For them the relay has a second address, `/tools/mcp`, with a named tool for every command: `find_contacts`, `create_event`, `take_photo` and so on. It's the same account and sign-in. The relay turns each call into the `exec` or `view` call it stands for, so the phone runs the same command, with the same checks and the same entry in Activity. The phone doesn't know which address the AI app used.

## What happens to a request

1. The AI app sends a tool call with its access token. It usually goes to the relay, our server on Cloudflare, which passes it down a connection the phone has already opened. On Android it can also go straight to the phone.
2. The phone checks the token and works out which agent is calling. That answer comes from the connection. Nothing the caller writes in the request can change it.
3. Receptor checks the command against the agent's mode, the abilities you've shared with it and the phone's own permissions.
4. If the mode says to ask, Receptor shows you what will happen and waits for your fingerprint or face.
5. The command runs. What the agent asked for, and whether it worked, is written to Activity. Opening an entry shows the file, photo, contact or event it touched and any link it made.
6. The answer goes back the way the request came. One-time codes that Receptor recognises are replaced first, unless you've allowed that agent to read them.

The phone makes the decisions. The relay can pass on a request to pause or disconnect an agent, which the phone checks for a valid signature. There is no message for giving an agent more access or lifting a pause.

## Camera sessions

Each `cam photo` call takes one photo. On iPhone and in Ask me first on Android, one approval lets the same agent use either lens and open the photos it took in that session with `view`. Read only cannot start a session. Other Android modes that allow photos need no further approval.

Each photo has a three-second countdown on a live preview. Done cancels a pending shot. Leaving the app, losing access, another approval or five minutes without a photo ends the session. Each shot has its own Activity entry.

## Android

### Why it's several apps

On Android, every app has its own user account in the system, and [apps can't read each other's data](https://source.android.com/docs/security/app-sandbox). Receptor uses that to keep the AI's scripts away from your permissions.

| App | Package | What it does |
| --- | --- | --- |
| Receptor | `app.receptor.broker` | Holds the Android permissions, makes the decisions, asks you, records Activity and answers MCP requests. It never runs scripts. |
| Receptor Code | `app.receptor.runtime` | Optional. Passes on web traffic for agents that may only reach the sites you allow. |
| Receptor Sandbox, eight copies | `app.receptor.sandbox.offline1` to `4`, `online1` to `4` | Optional. Each copy runs one agent's scripts. The offline ones don't have Android's internet permission. |
| Screen, PIN Unlock, Texts, Places | `app.receptor.module.*` | Optional. Each adds one ability and the Android permissions it needs. |

There are eight sandbox apps because Android gives a user account to each installed app. Two agents can only be kept apart if their scripts run in two different apps, and the number has to be fixed when the apps are built.

The apps talk to each other over [Binder](https://source.android.com/docs/core/architecture/ipc/binder-overview), Android's way for apps to call one another. Each side checks the other's package name and signing certificate, which is why all the APKs have to be signed with the same key. [Modules](modules.md) explains how an optional app gets approved, and the [module contract](module-spec.md) has the exact interfaces.

### Code layout

Each part can only use the parts it points to.

```mermaid
flowchart TB
  broker["broker: the Receptor app"] --> server
  broker --> androidkit
  broker --> uikit
  runtime["runtime: Receptor Code"] --> server
  sandbox["sandbox: script runner"] --> shellkit
  shellkit --> androidkit
  shellkit --> shell
  server["server: MCP and sign-in over HTTP"] --> shell
  androidkit["androidkit: shared Android code"] --> shell
  shell["shell: running programs"] --> core
  uikit["uikit: shared screens and theme"] --> core
  modules["modules: Screen, PIN Unlock, Texts, Places"] --> core
  modules --> uikit
  core["core: rules, no Android code"]
```

`core` holds the rules, such as what each mode allows. It has no Android code in it, so its tests run on any computer. `LayeringConventionTest` fails the build if someone adds a dependency that isn't allowed.

Inside `broker`, folders are named after what they're for (`approval`, `health`, `notify`), and each `receptor` command sits next to the feature it belongs to.

### Photo search

Search covers photos the owner picked and photos in folders shared with the calling agent. If a photo appears in both, search keeps the picked copy. `core/shared` holds the pure rules and contact sheet layout. `broker/shared` finds and indexes photos on Android and renders JPEGs. The broker checks sharing again before returning results and before drawing each thumbnail on a contact sheet.

Subject and text search use Google ML Kit through Google Play services. The manifest removes `MlKitInitProvider` so ML Kit doesn't start at launch. When the owner turns on a search, the broker requests only that model through `ModuleInstallClient`. The broker checks for an installed model before it checks connectivity. A missing model offline and a failed download give the same failure in settings and search. An offline download retries when Android validates the connection, provided the search is still on.

The broker stores index rows in a separate SQLite database in Android's no-backup directory. When the owner turns off a search or clears the index, the broker records the pending deletion in `broker.db` settings and immediately blocks reads of stale data. It retries deletion at startup, during background jobs while the phone charges, and before the next use of the index. Background indexing also waits for an unmetered network, because a picked photo may have to come from the owner's cloud library.

## iPhone

The mode decides whether an agent can ask for changes. Careful and Ask me first allow requests. You approve changes with Face ID or Touch ID.

iOS doesn't let an app control other apps, read their notifications or run downloaded programs, so the iPhone app is a single app without modules or scripts. `exec` accepts one `receptor` command at a time.

`ReceptorCore` holds the rules and `ReceptorProtocol` the shared definitions. Both are plain Swift and are tested on Linux as well as macOS. `ReceptorApple` has the screens and everything that touches iOS.

When the app opens or returns from the background, Receptor checks whether Apple requires an age range. On iOS 26.4 and later it checks the required features, on 26.2 and 26.3 it checks eligibility, and on older versions it skips the check. It asks for a single boundary at 18. An under-18 answer stays in the device-only keychain. It ends waiting requests, closes the link and blocks background wakes. An adult answer clears the block. Receptor checks again when it returns from the background in case another person uses the device. A declined or unanswered check leaves access unchanged and waits until the next launch. A recheck skips an open approval and leaves existing access in place while Apple answers. Background wakes never wait for Apple’s age service.

iOS also stops apps in the background. When a request arrives for a sleeping iPhone, the relay asks Apple to start a Live Activity or deliver a silent push notification. Receptor wakes, connects, answers and goes back to sleep. That's why an iPhone always needs the relay.

Receptor can also be woken by starting a Live Activity, a card on the Lock Screen. iOS gives Receptor a separate token for this, and Receptor registers it with the relay. The card says that an AI app is waiting, then names the app and the ability it uses. It never shows the question, the command or a result. The card pops up over other apps once per conversation, when the AI agent or app first uses an ability while the device is unlocked. iOS can also show a new card briefly when it starts. Receptor counts one agent or app as one conversation until it has been quiet for 10 minutes. If no card is showing, a silent notification with the same words appears for a few seconds instead. A start goes through the same steps as any other wake and grants nothing. The card goes when the connection closes, when Receptor opens or when the owner pauses it. If the start arrives after the relay has given up, Receptor removes the card and doesn't connect.

The owner can turn on subject search and text search separately in Photos. Each switch needs Face ID to turn on. Apple Vision classifies local previews with `ClassifyImageRequest` and reads text with `RecognizeTextRequest`. Only background text indexing can download images from iCloud, over unmetered Wi-Fi. Receptor registers a `BGProcessingTask` at launch so iOS can run the indexer while the phone charges.

The private SQLite index stays out of backups. Its `completeUntilFirstUserAuthentication` protection lets indexing continue with the screen locked after the first unlock. Receptor saves pending deletions before removing data and retries unfinished work after a restart.

`photos search --sheet` and `photos sheet` use the CPU to draw up to 48 numbered thumbnails into a JPEG without source metadata. The command records the saved file in Activity so the owner can open it with Quick Look.

## The relay

An AI app that runs in the cloud can't reach a phone directly, because mobile networks don't accept incoming connections. So the phone opens a connection to the relay and keeps it open, and the relay passes requests down it.

The relay is a [Cloudflare Worker](https://developers.cloudflare.com/workers/) with a [Durable Object](https://developers.cloudflare.com/durable-objects/) for each phone, each account and each connected AI app. It handles sign-in, usage limits, the web dashboard and connections that use more than one phone. If a phone is offline, it says so.

The relay can read the requests it passes on. [Safety and privacy](safety.md) explains what that means for you. You can also [run your own](self-hosted-relay.md), or use Android [without one](direct-access.md).

For details, see [the relay](relay.md) and [several phones, one connection](multidevice.md).

## Sign-in

Receptor uses [OAuth](https://oauth.net/2/), the same kind of sign-in as "Sign in with Google", with one difference: the phone gives out the access. A new connection shows a number, you match it on the phone, choose a mode and confirm. Access tokens last about 15 minutes, only work for Receptor and are renewed in the background.

## Shared definitions

[`protocol`](../protocol/README.md) lists what the apps and the relay must agree on: the tools, commands, exit codes, reasons for a refusal and the messages between phone and relay. Each app's tests compare its code with those files, so a change to one side fails until the other side matches.

## Decisions worth knowing

**Commands instead of many tools.** The first design looked at tools such as "zip these photos". Each one solved one job, and the next request needed another tool.

**Several APKs instead of one.** If scripts ran inside the main app, a script could use its permissions directly and skip every check.

**Reading a stranger's words changes what happens next.** After an agent reads a notification, a text or a file, Receptor treats it as possibly influenced. The next thing it tries to send needs your approval, even if that would normally go through. The same goes for changing a contact or event. Your approval covers what it has read so far, until it reads something new. Autopilot and Full access are the exceptions: they never ask.

**Receptor doesn't guess which phone you meant.** If an AI app is connected to several phones, it has to name one in every request. If that phone is offline, the request fails instead of going to another one.

**Updates keep your data.** Stored data is upgraded one step at a time and never wiped. [Data upgrades](data-upgrades.md) has the method.
