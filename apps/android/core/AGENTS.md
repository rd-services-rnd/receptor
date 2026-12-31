# core

Pure Kotlin on the JVM. Everything here is testable without a phone.

- `android/` parses intent actions and extras supplied as plain values. Android components extract the inputs. See `BrokerOpenInput` and `BrokerServiceInput`.
- `screen/` holds domain rules for node traversal, gestures and saved PIN placement. `modules/screen/` defines the Binder contract with the provider. `cli/screen/` parses command arguments such as selectors, coordinates and durations.
- `cli/`: the `Command` base, argument parsing and `Reasons` (refusal names agents script against). `Exit` codes live in `Common.kt`.
- `policy/`: decisions over values: each agent's mode and settings (`AgentMode`, `AgentSettings`, `AgentChange`, `ModeView`, `InternetAccess`), tiers, code redaction (`Redact`, `RecentCodes`), whether a tap or typing in a messaging app asks (`MessagingGate`; the apps themselves are detected by `apps/MessagingApps`), and how hidden characters show in a request (`RequestText`).
- `net/`: sandbox egress rules: site pattern parsing and matching (`SitePattern`), the egress decision over an agent's internet setting, allowed sites and blocked sites (`EgressDecision`), TLS ClientHello inspection (`TlsClientHello`), and plain HTTP `Host` inspection (`HttpHostHeader`).
- `auth/`: the OAuth authorisation server's logic over an `OAuthStore`.
- `mcp/`: the MCP protocol.
- `audit/`: the hash-chained audit log over an `AuditStore`.
- `wire/`: the frames of a `receptor` command (`Wire`), the requests the connection server makes of the broker (`BrokerRequest`, `BrokerMethod`), the egress lease and policy messages (`EgressLease`, `EgressWire`), who is on the other end (`Peer`: Receptor Code `app.receptor.runtime` or a sandbox, with its uid; `PeerInstance` adds the process), and the Code command attachment wire (`CodeAttach` for `open_command` code 4 and `CodeCommandHello`, which rejects a hello that says who is calling).
- `socket/`: framing on a command's stream: stdin frames (`SocketStdin`), socket path kinds (`SocketPathKinds`) and `BoundedLineReader`, which enforces the 512 KiB line cap.
- `sandbox/CodeRuntimeCall` reserves 100 to 199 for the runtime, apart from the slot transactions. `SandboxPreparationPlan` decides whether a slot is ready, needs a wipe first or must be left alone, on first access and on a move.
- `sandbox/`: the one registry of sandbox apps (`SandboxSlot`): `app.receptor.sandbox.offline1` to `offline4` without the INTERNET permission, `online1` to `online4` with it. Each run's CLI socket name starts with the sandbox's package. The binder protocol the broker drives a sandbox with: `SandboxCall` (codes and parcel shapes), `SandboxBinder` (names, answer codes, who may call), the JSON of each call and frame, the run request and its limits (`CodeRunRequest`, `CodeSandboxLimits`, `SandboxCallRules`), `CodeRunBudget` (owner-wait-paused run-lifetime accounting), the `SandboxLaunch` the runner starts, and `SandboxReply`, which tells a refused transaction from a dead binding. The lifecycle rules: which slot a move uses (`SandboxPlan`) and the storage limit (`SandboxLimit`, `SandboxFull`).
- `items/` reads calendar events and contacts (`CalendarEvents`, `ContactsSearch`). `changes/` adds, edits and deletes them. `shared/` lists and requests the photos and files the owner picked. The broker's side of each is in its `changes/` and `shared/`.
- `events/`: cron, event filters, webhooks.
- `files/`: link kinds, the choice of the address a share or upload link is built on (`FileLinkAddress`), and what `view` found (`ViewOutcome`).
- `connect/`: the apps the Connect screen offers, one registry (`ConnectClient`) with each app's kind of steps (`ClientSteps`), the ways to connect without set-up and which of them an agent reconnects by (`ConnectStep`), and which connection signed in while the steps waited (`ConnectSignIns`).
- `gateway/` defines the phone’s relay protocol, including enrolment, frames, routes and reply credits.
- `remote/` checks signed enrolment statements and remote requests to narrow access. See `RemoteNarrowingCheck` for verification and `StoredRemoteSeq` for sequence numbers.
- `activity/`: the fix a refusal offers on Home and in Activity (`Fix`, `findFix`).
- `connection/`: the Home header line (`HomeLine`), the Receptor address state (`HostedKind`) and each connection's health for the owner's dashboard (`ConnectionHealthPage`, `ConnectionHealth`, `SignInHealth`; calls are counted by `audit/AgentCalls`).
- `nav/`: pure navigation stack transitions (`NavStack`, `NavEntry`) and state snapshot serialisation (`NavSnapshot`).

Rules here: no `android.*`, no Ktor, no clock or random read directly (take `Clock` or a source as a parameter). A rule the broker applies belongs here when it can be stated over plain values.

Clock and entropy sources are supplied by callers. `Clock` and `Ids` have no system defaults; exported command file names use `Io.clock`, and webhook secrets take a byte source.

Tests: `./gradlew :core:test` from `apps/android`.

The fallback owner label and the owner-setting/configuration blank-value rules live in `prefs/OwnerName`.

Known second door: `cli/BatchWords` splits `receptor batch` steps with looser rules than `mcp/ReceptorCommandLine`, which reads `exec` lines. Agents rely on both, so they stay apart.
