# Receptor

Receptor lets an AI agent use the owner's Android phone or iPhone. It is an MCP server with two tools, `exec` and `view`, and the relay can also offer each command as a tool of its own. The agent runs shell commands, and the phone's features are subcommands of `receptor`. The design is in `docs/architecture.md`. Read it before you change behaviour, and update it when a decision changes.

Most modules have their own `AGENTS.md`. Skills live in `.agents/skills/`, and `.claude/skills` links to them. On Windows, enable Developer Mode and run `git config --global core.symlinks true` before cloning. Keep this file under 24 KB, with detail in module guides or skill references.

## Map

| Module | Path | What it is | Layer |
| --- | --- | --- | --- |
| `core` | `apps/android/core/` | Pure Kotlin (JVM): command framework, policy, MCP protocol, OAuth server logic, audit chain, wire format. | Domain. No Android, no Ktor. |
| `shell` | `apps/android/shell/` | Pure Kotlin (JVM): running the agent's processes (`Shell`, jobs, `PATH`, bundled links, `view`'s file reading). | Edge. No Android, no Ktor. |
| `server` | `apps/android/server/` | Ktor HTTP server: `/mcp`, OAuth endpoints, files, the hosted-address link. | Data/edge. No Android. |
| `broker` | `apps/android/broker/` | The Receptor app: permissions, Android calls, approvals, audit store, the owner's UI (Compose). `broker/connection/BrokerConnectionHost` hosts MCP and the Receptor address. | UI, state and Android edges. |
| `runtime` | `apps/android/runtime/` | Receptor Code (`code/1`). Passes on web traffic for offline sandboxes whose agent may reach allowed sites. | Android edge. |
| `androidkit` | `apps/android/androidkit/` | Android library shared by the phone apps: image decoding, hosted enrolment storage, network signals, phone socket headers, heartbeat reading and wake-lock hold. No native binaries or Ktor. | Android edge. |
| `uikit` | `apps/android/uikit/` | Android library of shared Compose parts: theme, icons, buttons, rows, pages, sheets, Android permission requests and the fingerprint prompt. It knows nothing about agents, abilities or stored settings. | UI. |
| `shellkit` | `apps/android/shellkit/` | Android library for the sandboxes: the bundled native tools and `receptor`, opening regular files, the log and the process kill. | Android edge. |
| `sandbox` | `apps/android/sandbox/` | Receptor Sandbox: one app per slot in `core/sandbox/SandboxSlot` that runs one agent's processes, driven over Binder. No UI. | Android edge. |
| `modules:*` | `apps/android/modules/` | Screen, PIN Unlock, Texts, Places and shared Binder code. | Android edge. |
| `cli` | `apps/android/cli/` | The `receptor` command inside the shell (Go). | Edge. |
| `native` | `apps/android/native/` | Build script for bash, curl, jq and friends (NDK). | Build. |
| `relay` | `services/relay/` | The hosted-address relay (Cloudflare Worker, TypeScript), with the owner's dashboard. | Edge. |
| `site` | `site/` | The receptor.sh marketing site: plain HTML and CSS, assembled by `site/build.sh`, served as Worker static assets. | Edge. |
| `conventions` | `conventions/` | Convention tests over the whole repository, including the comment check. | Tests only. |
| `protocol` | `protocol/` | What every Receptor app keeps, as plain JSON: the MCP tools, exit codes, refusal reasons, the `receptor` commands and the phone-to-relay protocol. Tests in each app check its code against it. | Contract. |
| `ios` | `apps/ios/` | The iPhone app ([guide](apps/ios/AGENTS.md)). | Domain and Apple edges. |

Run Gradle from `apps/android/` for the app. See [Android providers](apps/android/modules/AGENTS.md) and the [docs index](docs/README.md).

Allowed dependencies: `broker` → `server` → `shell` → `core`; `broker` → `androidkit`; `broker` → `uikit` → `core`; `runtime` → `server`; `sandbox` → `shellkit` → `shell`; `shellkit` → `androidkit` → `shell`; `shellkit` → `shell`; provider dependencies are in `apps/android/AGENTS.md`. `core` and `shell` import nothing from Android or Ktor. `broker`, `runtime` and `sandbox` never import each other; `broker` calls Receptor Code and the sandboxes over the Binder protocols in `core/sandbox` and `core/wire`. `LayeringConventionTest` enforces this.

## Commands

- JVM tests: `cd apps/android && ./gradlew :core:test :shell:test :server:test` (no Android SDK needed).
- Convention tests: `apps/android/gradlew -p conventions test` from the root.
- Broker and sandbox unit tests: `cd apps/android && ./gradlew :broker:testDebugUnitTest :sandbox:testOffline1DebugUnitTest` (needs the Android SDK and Go). All 8 sandbox apps: `./gradlew :sandbox:assembleDebug`.
- Google Play bundles: `cd apps/android && ./gradlew :broker:bundleRelease :runtime:bundleRelease`.
- CLI: `cd apps/android/cli && go vet ./... && go test ./...`. Relay: `cd services/relay && npm ci && npm run typecheck && npm test`. Site: `site/build.sh` writes `site/dist`; `(cd site && npm ci) && site/test.sh` checks it.
- iOS core: `cd apps/ios && swift test` (Linux or macOS, Swift 6.4+).
- CI follows changed folders. `build.yml` checks Android and the CLI, skipping broker and instrumentation checks on drafts, and on `main` builds the [APKs](docs/install.md). Only a manual `publish_feed` run publishes updates (`tools/update-feed.sh`). `relay.yml`, `site.yml`, `device-checks.yml` (emulator) and `ios.yml` (app only when public or by hand) test their parts. `relay-deploy.yml` deploys `main`. `conventions.yml` always runs.

## Tier 1: never break

1. **A phone's MCP tools stay `exec` and `view`.** New abilities are `receptor` subcommands. The relay also offers one named tool for each command at `/tools/mcp`. A named tool only turns its arguments into one `exec` or `view` call, so the phone's checks and Activity stay the same. A new command gets its named tool in `services/relay/src/tools/named-tools.json` in the same PR.
2. **Outbound or irreversible acts are always audited** and shown in Activity: sending, calling, deleting, sharing location or files. Whether they also ask on the phone is the owner's setting, never the agent's.
3. **The agent can never change** approval, permission, risky-ability or app settings. It can't turn off the audit log or the kill switch. Only the owner can, on the phone, with a fingerprint where the UI asks for one. The owner's signed-in dashboard may ask to add a device, which the owner approves on that device with a fingerprint. The dashboard may only narrow access: pause everything or one agent, or end one or every connection, by a command the relay signs and the broker checks.
4. **Risky abilities are owner switches.** Codes, password fields, Settings, permission screens, hidden and financial apps, the lock-screen PIN, Receptor's own screens and answering its own requests each need the fingerprint to turn on and are audited. Only an agent in Full access, or a Custom agent the owner gave that ability to with the fingerprint, uses one. They stay on until the owner turns them off. Camera has its own fingerprint-protected switch and per-agent grant. An agent that can act can take visible photos. Ask me first requires a fingerprint to start each camera session, even in a batch. It covers both lenses and viewing that session's photos while the camera stays open. Only an agent with the Camera ability, which Full access includes, may launch Camera through Screen. Running code belongs to the agent's mode: Trusted and above, or Custom with it on. Giving it needs the fingerprint. The risk level on Home is the strongest risky thing that is on, across the phone and every agent.
5. **No secrets in the repository**, a PR or a log. Tokens and keys are made on the device. PINs are sealed with the hardware keystore, held as a `SavedPin`, and never shown, not even to the owner.
6. **A refactor preserves behaviour exactly.** An intended change is its own commit, described plainly, with a test that pins the new behaviour.
7. **Public-API names don't move** without a migration or keep rule and the maintainer's approval. See "Names that are a public API".
8. **Updates keep the owner's data.** A change to a table or to the JSON stored in a row adds an upgrade step to `broker/upgrade/BrokerUpgrade`, which raises `BrokerSchema.VERSION`, plus a fixture for the new version and its schema hash in `BrokerSchemaHashes`. A step never wipes data or touches audit rows. When an older build can still read the data, add the new shape first and clean up in a later release. Never edit a shipped step. `docs/data-upgrades.md` says how.
9. **Validate at the boundary.** Input from outside the process is parsed into a typed value where it enters: MCP requests, socket frames, intents and extras, deep links, files, the clipboard, notification and screen text, rows read back from older builds. Inside, trust the type.
10. **Trust comes from the trusted context.** Who is acting and what they may reach come from the authenticated connection and the socket's peer credentials, never from the caller's input.
11. **Every absorbed failure leaves a log line.** A `catch` or `runCatching` that doesn't rethrow logs one event: a stable message, ids and counts, never message text, numbers or other personal data. A failure that is deliberately dropped says who handles it in the name of the function that drops it.
12. **Dependencies are pinned** to exact versions: the version catalogue, Go modules and every `package.json`. `DependencyPinningTest` enforces it.
13. **A failing convention test is fixed in the code**, never by widening a pattern, raising an allowlist or adding an exception. A pattern changes only to remove a false positive, with a test that pins the case.
14. **No comments** (see below). A banned comment fails the build.
15. **British spelling** in user-facing text. Plain, short sentences.

## Tier 2: strong defaults

Depart from one only with a reason stated in the PR.

- **Code reads on its own.** A reader understands a function from what is on the page. If a call needs its implementation read, rename or restructure it.
- **Read top to bottom.** Guard clauses first, then the main path. Two functions that do the same job for different things are written in parallel, so laying one over the other shows only the differences.
- **One door per concern.** Each cross-cutting job has one implementation. A second copy is a defect even when it works. See "Doors".
- **Reuse before you build.** Look for an existing helper first. A new mechanism (cache, queue, retry loop, event bus) is raised with the maintainer before it is built.
- **One home for each rule.** A list, key, label, pattern or helper typed out twice is a defect. App labels, for example, come from one function, not one per file.
- **A registry, not scattered branches.** When behaviour varies by kind, one enum or sealed hierarchy declares it (`Risks.Switch`, `Outbound`). A `when (kind)` repeated across files is a defect.
- **No magic values.** Database keys, audit actions, routes, channel ids, limits and durations come from one typed definition, never a literal at the use site.
- **State is explicit.** A sealed type or its own field, never a nullable or sentinel that "means" something.
- **A pure core.** Rules that decide things are pure functions in `core`, tested on the JVM. Android calls, I/O and time sit at the edges and are passed in.
- **Assemble context once.** What a flow needs is built by one function and passed down as an argument, not rebuilt further down.
- **Package by owner concept.** A package is a concept from the Map or Doors (`health`, `sandbox`), never a kind (`utils`). Aim for 6 to 25 files; over 40 is a defect. An app's root package is the composition root: manifest entry points and wiring only. A command sits beside its feature, not in `commands/`.
- **One concept per file; packages over prefixes.** Split a file past about 300 non-blank lines along its seams. Over 400 is a defect: `FileSizeConventionTest` enforces the limit.
- **Theme tokens, not literals.** Colours, sizes and spacing come from `ReceptorTheme` and `Dimens`.
- **No placeholder data** shown to the owner as if it were real.
- **Smallest change that does the job properly.** When a change keeps growing, stop and look for the simpler design.

## Naming standard

Names are promises, kept exactly. A function does what its name says and nothing more: no hidden write, network call, retry or audit entry. If it does more, rename it or split the extra out. Longer and exact beats short and vague. Name the operation at its own level, not the caller's goal and never the type (`appList`, `dbStore`). A misleading name is a bug.

| Verb | Means | Writes? |
| --- | --- | --- |
| `get` | Returns the thing; throws when it is missing. | No |
| `find` | Returns the thing or `null`. | No |
| `list` | Returns many, possibly none. | No |
| `create`, `update`, `delete` | Write. `save` is an upsert. | Yes |
| `record` | Appends to the audit log or event log. | Yes |
| `parse` | Turns untrusted input into a typed value or throws. | No |
| `to`, `map` | Converts, with no I/O. | No |
| `build` | Assembles a value, with no I/O. | No |
| `is`, `has`, `can`, `should` | Returns a Boolean. | No |
| `require` | Throws when false. | No |
| `handle`, `on` | An event handler, and nothing else. | Maybe |
| `sync` | A two-way reconcile. A one-way copy is `copy` or `push`. | Yes |
| `ask` | Shows the owner a request and waits for the answer. | Yes |

- Booleans are predicates: `isLocked`, `hasPin`, `canType`.
- Quantities carry their unit: `timeoutMs`, `waitSeconds`, `radiusM`, `sizeBytes`.
- Classes are nouns. A file is named after its main declaration. Packages are lowercase concepts (`broker.connection`, `broker.modules`, `broker.upgrade`), never prefixes on file names.
- Commands are classes named after their `receptor` subcommand: `screen unlock` is `ScreenUnlock`.
- Tests are `<Subject>Test`, and test names state behaviour in plain words, with no people, dates or tickets.
- A rename that breaks this standard goes in its own rename PR, never inside a feature or a fix.

## Names that are a public API

Something finds these by string, or they are stored. Moving one needs a migration or keep rule and the maintainer's approval.

- Manifest components in every app (activities, services, receivers, the tile, the accessibility and notification services, the sandbox's `SandboxModuleService`), and the meta-data keys `receptor.commit`, `receptor.branch`, `receptor.built`.
- Package names `app.receptor.broker`, `app.receptor.runtime` and the sandboxes `app.receptor.sandbox.offline1` to `offline4` and `online1` to `online4` (`core/sandbox/SandboxSlot`, `protocol/sandboxes.json`). The broker checks the caller's package and signing certificate by uid.
- `Db` tables and columns, and every key passed to `db.find` and `db.save` (settings, risky switches, sealed PINs, allowlists).
- The Keystore alias for sealed PINs, and the approval key alias.
- Serialised field names (`@Serializable` classes in `core/auth`, `core/wire`, `core/audit`, `Prefs`), the audit hash chain format, and audit action names (`risk.on`, `app.allow` and so on), which Activity and agents read.
- `receptor` subcommand names, flags, JSON output keys, exit codes and refusal reasons (`Reasons`). Agents script against them.
- MCP tool names and schemas, OAuth endpoint paths, and the relay's HTTP paths.
- Notification channel ids (`requests`, `status`, `reminders`, `access_reminders` in the broker).
- The egress lease protocol between Receptor Code and the broker (`core/sandbox/CodeRuntimeCall`, `core/wire/EgressLease`, `core/wire/EgressWire`), and the command stream between a sandbox and the broker (`core/wire/CodeAttach`, `core/wire/CodeCommandHello`, `core/wire/Wire`).
- The sandbox binder protocol: `SandboxBinder` (descriptor, service name, answer codes), the `SandboxCall` codes and parcel shapes, and the JSON of `CodeRunRequest`, `SandboxRunFrame`, `SandboxHold`, `SandboxReadFile`, `SandboxUsage` and `ViewOutcome` (`core/sandbox`, `core/files/ViewOutcome`, pinned by `protocol/sandboxes.json`).
- Every name and value in `protocol/`, including the constant names it uses for exit codes. Change the file and the code in the same PR.

## Doors

| Concern | The one door |
| --- | --- |
| Clock and randomness in core | Caller-supplied `Clock`, `Ids` and webhook byte source; command exports use `Io.clock` |
| Stored keys | `core/prefs/StoredKey` (fixed keys, scoped families and preference files) |
| Database | `broker/Db.kt` (`Db`, `SqlOAuthStore`, `SqlAuditStore`); upgrades one step per version in `broker/upgrade/BrokerUpgrade` |
| App labels | `broker/apps/AppLabels` (`buildAppLabels`) → `core/apps/AppLabels` |
| Owner settings | `broker/Prefs.kt`; risky switches in `Risks`; hidden apps in `DenyList`; several abilities on with one fingerprint in `AbilitySwitches.askToEnable` |
| Ability status | `core/abilities/AbilityStatus` (with the word agents read), reached as `Abilities.toStatus` over the facts from `Abilities.getGrantFacts`; owner labels in `AbilityStatusText`; when a grant saves the choice, `core/abilities/GrantFlow` |
| Audit log | `core/audit/AuditLog`, reached as `app.audit.record` |
| Update feed | `core/update`, `server/update/UpdateFeedClient`, `UpdateFeedWatch` and `broker/phone/FeedUpdates` keep the newest feed entry. The owner installs and updates every APK through Android. |
| Address of a share or upload link | `core/files/FileLinkAddress.find` |
| Agent commands | `core/cli/Commands.kt` (`Command`, `Reasons`), exit codes in `core/Common.kt` (`Exit`); registered in `BrokerCommands` |
| Acting on the screen | `AppGate.admit` before every act in an app |
| Android access an ability still needs | `core/abilities/GrantPlanner` plans the steps (`GrantKind`, `PartKind`); every one is asked through `ui/screens/GrantActions`, shared by the ability page and the grant walk |
| Permission mode | Each agent's mode: rules in `core/policy` (`AgentMode`, `AgentSettings`, `AgentChange`, `ModeView`, `ModeText`, `SendGate`), stored as `core/prefs/StoredAgent`; reads and owner writes in `broker/agents/OwnerPermissions` (`OwnerPermissionWrites` for one agent, `askPhoneSwitch` for phone switches), reached through `rememberPermissionAsker` in the UI; the calling agent's risky use through `CallingAgent` and `Risks.isOnForCallingAgent` |
| Taint (read content from others) | `Sessions.mark` and `markUntrusted` with a `core/policy/Taint` |
| Asking the owner | `Approvals` (requests), `rememberFingerprint` over `uikit/fingerprint`, `uikit/sheet/ConfirmSheet` and, for a short question with no fingerprint, `uikit/sheet/ConfirmDialog` (UI) |
| The fix a refusal offers | `core/activity/Fix` |
| Sealing a secret | `modules/pin`'s `PinSeal` (hardware keystore) |
| Notifications | `BrokerNotifications` |
| HTTP server | `server/http/Http.kt` |
| Receptor Code ↔ broker | `ModuleClient.callLease` with `core/wire/EgressLease`, answered by `runtime/CodeModuleService` |
| A sandbox's commands | `sandbox/CodeRunBridge` → `broker/sandbox/CodeAttachBinder` over `core/wire/CodeAttach` |
| Sandbox calls | `core/sandbox`. The broker calls `SandboxModuleService` (`code/1`) through `broker/sandbox/CodeSandboxes` over `androidkit/SandboxClient`. See `SandboxAssignments` for slots. |
| Who is calling the broker | `broker/agents/PeerLookup.find(uid)` delegates to `androidkit/ReceptorPeerLookup` over `core/wire/Peer.find`. Sandbox names come from `core/sandbox/SandboxSlot` |
| Hiding codes | `core/policy/Redact` |
| Navigation | `ui/Nav.kt` (`Route`); the main pages in `ui/MainTab` |
| Theme | `uikit/theme` (`ReceptorTheme`, `Dimens`), set up for the base app by `ui/BrokerTheme.kt` |
| Logging | `BrokerLog` (broker), `RuntimeLog` (runtime), `SandboxLog` (sandbox); caller-supplied `core/FailureRecorder` for core and server. Stable events only; no exception details or personal data. |

Known second doors are listed in each module's `AGENTS.md` until a layer removes them.

## Comments

Code explains itself. The default is no comment, and deleting one is the default fix.

- **Needing a comment is a refactor signal.** A unit goes into the name. What a block does becomes a function named for it. A rule over values becomes a type or a constant. A trap or invariant becomes a test that fails when it is broken. An Android quirk becomes a named guard function with a test.
- **Banned:** anything that points outside the code: people, dates, PR or issue numbers, spec section ids like `(D10)`, reviews, "as asked", history ("previously", "no longer"), personal machines, commented-out code and `TODO`. A real task is an issue.
- **Also deleted:** narration of the next lines, restating a name or type, section banners (a file that needs banners needs splitting), arguments for the change, descriptions of another file, sample values.
- **A single line survives** only when no name, type, function or test can carry it, and the PR lists each survivor with why.
- **KDoc is a comment.** Receptor publishes no library API.
- **Scope.** `CommentConventionTest` checks Kotlin, Gradle, Go, TypeScript and shell sources. Manifest and resource XML, R8 keep rules and workflow YAML may keep a one-line reason where no test can hold it. `conventions/AGENTS.md` lists what is checked and what is not.
- **Exempt from the budget:** tool directives in their own language and a shebang on line 1, listed in `conventions/AGENTS.md`. The banned list still applies to their text.
- **Budget.** Every module stays under 0.5% comment lines with zero banned. There is no allowlist: a comment over budget or banned fails the build.

The banned patterns live in one place: `conventions/.../BannedComment.kt`. Personal names, hosts and networks go in the gitignored `conventions/local-banned-words.txt` (one regex per line), which the check reads when it exists. `PublishedTextConventionTest` holds the whole text of docs, Markdown, workflow YAML and config files (TOML, JSON, properties) to the same list, so docs use placeholders such as `<tailnet>` and "the owner".

## How to work a change

1. Re-check the problem against today's code before fixing it. If a claim no longer holds, say so with file and line, and don't fix it.
2. A bug fix starts with a test that fails on the bug.
3. Where tests are thin, write characterisation tests that pin today's output first, then refactor under them.
4. UI, lifecycle and concurrency bugs are reproduced on a device or emulator before the fix and checked there after. If none is available, say the fix is unverified.
5. A notable feature gets a test through its real entry point (a command through `Commands`, the MCP server through `EndToEndTest`), not only unit tests.
6. A test asserts the value that crossed the boundary, not something derived from it. It shows the value it expects, never a hash of it. Many cases go in a text file under the module's test resources, grouped by outcome (`CaseTable`, `ExpectedText` in `core`'s test fixtures).
7. Unifying two implementations: freeze both outputs over many cases first, in a test that shows them, move one caller per commit with identical output, delete the old one, and only then change behaviour.
8. Run the `finish-branch` skill before a PR leaves draft.

### Pull requests

- One concern per PR. Large work is a GitHub stack of small PRs, each building on the one below: `gh stack submit`, or `gh stack link` for PRs already open.
- A PR that changes owner-facing text runs `app-copy` on every line of each changed screen, old and "legal" lines too, and shows it before and after with folds open.
- Open PRs as drafts. Write in plain technical English: short active sentences, one idea each.
- Evidence is an artifact (a test run, a log, a screenshot), not a sentence claiming it. Don't report checks that found nothing.
- Merges are squash merges, done by the maintainer: `gh stack merge --squash` for a stack. After a lower layer lands, GitHub rebases the layers above. Rerun the tests of every PR whose tree touches the changed area.
- A PR whose changes land inside another PR is closed the same day, with a link to that PR.
- If you split work across sub-agents, you own the design and accept every change. Each implementer gets a self-contained brief and its own worktree, never pushes, and runs only the tests for what it touched. You run the full affected suites and check that nothing unused is left.

## Claude Code notes

- Use version 2.1.281 or later. Don't add a `CLAUDE.md`: it stops `AGENTS.md` loading.
- Sub-agent for reviews: `.claude/agents/rules-reviewer.md` (read-only).
