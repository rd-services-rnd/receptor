# apps/ios

Receptor for iOS: a single SwiftUI app and targeted extensions sharing an App Group container (`group.app.receptor.ios`, bundle ID `app.receptor.ios`), running `exec` exclusively in `"receptor"` mode plus `view`. Read the root `AGENTS.md` (`../../AGENTS.md`) and `docs/architecture.md` before changing behaviour.

## Map

| Target | Path | What it is | Layer |
| --- | --- | --- | --- |
| `ReceptorProtocol` | `apps/ios/Sources/ReceptorProtocol/` | Pure Swift contract types matching `protocol/*.json` (MCP tools, exit codes, refusal reasons, agent modes, commands, relay framing). | Contract. `Foundation` only. |
| `ReceptorCore` | `apps/ios/Sources/ReceptorCore/` | Pure Swift domain logic: policy, OAuth 2.1, MCP dispatcher (`exec` receptor mode + `view`), gateway framing/link, push-wake state machine, audit hash chain, `receptor` command parser, relay narrowing, ports. | Domain. `Foundation` and `CryptoKit` only, with `apple/swift-crypto` in its place on Linux. |
| `Receptor` | `apps/ios/ReceptorApple/` | The SwiftUI app, configured in `apps/ios/project.yml`. | Apple UI, storage and platform edges. |
| `ReceptorWidgets` | `apps/ios/ReceptorWidgets/` | The WidgetKit extension: the Home Screen status widget and the Pause Receptor control. It compiles a few app files listed in `project.yml` and reads `status.json` from the App Group. | Apple UI edge. |

`ReceptorApple` folders:

| Folder | What it holds |
| --- | --- |
| `App/` | Entry point, `AppLauncher` (starts the app once its files can be read), `AppAssembly` (builds every store, the MCP server and the router once) and the root tabs. |
| `State/` | `OwnerModel`, the one observable model the screens read, over `ReceptorCore/Owner` plans and `FileOwnerStore`. |
| `Commands/` | `AppCommandRunner` parses a call. `CommandFlow` takes one command through the gate (`IosCommandGate`), the owner's answer, its provider and the audit entry. `BatchCommands` runs each step of a batch through it. |
| `Capabilities/` | One provider per `receptor` command family, plus output printing, iOS access checks and App Shortcuts. |
| `Status/` | `status.json` in the App Group, the snapshot the widget reads, written whenever the pause or a waiting request changes. |
| `Notifications/` | The local notifications for waiting requests and files, and `NoticeCentre`, the port to iOS notifications. |
| `Problems/` | `OwnerProblems` checks for problems and holds what Home shows. `ProblemWords` holds the words of each card and notification, and `ProblemNotifier` schedules the notifications. `WakeReading` reads what stops iOS waking Receptor, for Home and `doctor`. |
| `Network/` | The local HTTP listener on port 8765 (Debug builds only), its Host/Origin check, the URLSession gateway ports, the hosted address (`HostedAddress`, built only when an enrolment exists) and push wake (`PushWake`, fed by `AppDelegate`). |
| `Storage/`, `Security/` | Files in the app's folder, the Keychain, the file audit and OAuth stores, the biometric gate. |
| `UI/` | Screens by area (`Home`, `Agent`, `Activity`, `Abilities`, `Settings`, `Connect`, `SignIn`, `Request`, `SharedFiles`, `Welcome`), shared parts in `Common`, page layouts in `Page`, and tokens in `Theme`. |

Allowed dependencies: `ReceptorCore` → `ReceptorProtocol`; `ReceptorApple` → `ReceptorCore` + `ReceptorProtocol`; `ReceptorWidgets` → `ReceptorCore`. SwiftPM targets (`ReceptorProtocol` and `ReceptorCore`) must have zero `UIKit`, `SwiftUI`, `Security`, `LocalAuthentication`, `Combine`, or `Darwin`-only imports so they build and test cleanly on Linux and macOS. The one exception is `CryptoKit`, imported behind `#if canImport(CryptoKit)` with `Crypto` as the `#else`; `AppleCryptoConventionTest` keeps swift-crypto out of the app.

## Deployment and UI

- Deployment floor: `iOS 26.0`, built with the `iOS 27.1+` SDK for iPhone Duo support. Guard newer APIs.
- Interface: Liquid Glass system chrome on navigation, toolbars, tab bars and standard presentation controls over Receptor's flat, opaque reading surfaces, respecting the iOS 27 transparency slider, Reduce Transparency and Increase Contrast.

## Commands

- Core and protocol tests (Linux or macOS, Swift 6.4+): `cd apps/ios && swift test`
- Convention tests (from repository root): `apps/android/gradlew -p conventions test`
- Xcode project generation (macOS only; `.xcodeproj` is gitignored): `cd apps/ios && xcodegen generate`
- App build and tests (macOS, Xcode 27.2 or later): `xcodebuild -project Receptor.xcodeproj -scheme Receptor -destination 'platform=iOS Simulator,name=iPhone 17' test`. `-only-testing:ReceptorAppleTests` runs the unit tests, `-only-testing:ReceptorUITests` the screen tour.

## Rules

Follow the root `AGENTS.md` (Tier 1, Tier 2 and naming standard) without exception:

- Zero comments in Swift and JSON files (except line 1 `// swift-tools-version: ...` in `Package.swift`).
- British spelling in owner-facing text; short, plain sentences.
- Naming standard: `get` throws, `find` returns `nil`, `list` returns an array, `parse` validates input or throws, `build` is pure assembly, `is`/`has`/`can`/`should` return `Bool`, and quantities carry their unit (`timeoutMs`, `waitSeconds`, `sizeBytes`).
- Exact dependency version pins in `Package.swift` with `Package.resolved` committed.
- One concept per file; keep files under 300 non-blank lines (hard limit 400).
- The dashboard's `/activity` and `/narrow` are answered only by `PhoneHttpGatewayHandler` (`PhoneHttpDashboardRoutes`), never on the phone's own address. `RemoteNarrowings` checks a narrowing's signature and sequence before the app applies it, and `OwnerState.planRemoteNarrowing` can only pause or remove.
- iOS allows an app about ten open calendar connections, and every `EKEventStore` in memory opens one when any calendar changes. So nothing keeps a store: each command and each question to iOS opens its own (`PerRunProvider`, `PerAskAccessSource`).
- `/mcp` answers a tool call as `text/event-stream` when the client accepts it, as Android does. `PhoneHttpRouter.answer` hands back the stream; `handle` collects its events into one reply.
- A page's buttons are written once and placed twice: `PageActionsAtLargeText` (or `ListActionsAtLargeText`) as its last content, and `actionsAtStandardText` (or `listActionsAtStandardText`) on the page. They stay pinned below the page at standard text sizes and scroll at its end at accessibility sizes, all together, so an approval and its refusal are never apart. `ActionPlace` holds the rule. Only Cancel in the camera countdown stays pinned at every size. A page that only says one thing is a `NoticePage`, or an `EndedPage` when it has Close. Never use `ContentUnavailableView`: it cuts its title at large text.
- Home, the Activity list and the status widget name a past day through `PastDay`: Today, Yesterday, the weekday, then the date. A time they show without a day heading says its day unless it is today, so the widget's timeline has an entry at midnight.
- `PauseReceptorIntent` is a `LiveActivityIntent` so the Pause control runs it in the app's process; the widget extension's `PauseEverythingAction` only refuses and logs.
- Push wake runs `HostedLink` with `reconnect: .onDemand`, so only `PushWakeDriver` opens the socket. Link states reach the driver in order through one `AsyncStream`; never call the driver from inside a `PushWakeLinkPort` method.
- The phone socket counts as connected once it opens (`WebSocketOpening`, the open callback), as Android's does. The relay answers the text frame `ping` with `pong` without waking, so `WebSocketPing` sends that, never a protocol ping. Any frame counts as the answer. With none in 15 s the session ends as a lost network and the link's usual path reconnects. A cancelled connect closes its socket.
- The Receptor address screen (`UI/Address`, `State/AddressModel`) follows Android's flow: sign in through `ASWebAuthenticationSession`, check the signed link with `EnrolLinkCheck`, confirm the account with Face ID or Touch ID through `SignInConfirmationCheck`, then `PushWake.startAddress` enrols with `HostedEnrolPass.signIn`. `HostedAddressProgress` in core decides what the screen shows. `PhoneAccess` decides what Home says, from `AddressTrouble` and a failure that has outlasted `LinkFailure.graceMs`. `ConnectPage` decides which page Connect shows: the app first, then sign-in, then the steps. The sign-in page states what is shared, and its Continue saves the owner’s agreement to share. The apps offered in Connect and their steps live in `ConnectApp`.
- Gateway requests reach the router through `EnrolledGatewayHandler`, which checks for a stored enrolment per request, so one handler and one dashboard serve the link before and after enrolment. Its OAuth base, the address the app shows and the origin of transfer links are `RelayEndpoint.gatewayBase`, as Android's `gateway_url`. The enrolment's `host` is not served by the relay, so nothing builds an address from it.
- Device sets follow Android. The phone announces `x-receptor-device-sets: 1`. Only a gateway `/mcp` call with a verified token marks the agent's session (`AgentSessions`, one per process) through `GatewayExchange.beginDeviceCall`, and the end frame then reports `readUntrusted`. A new command declares in `IosCommand.othersWords` whether its output can hold other people's words; `ReadMarks` marks the session from it. A failure message never quotes stored text. `files fetch` saves into the agent's `out/inbox` by default, and `--to` stays inside its `out/`.
- Every read under `shared/` goes through `AppFileLocation.read`, which starts an iCloud download, coordinates the read and gives up after 10 s. `SharedFiles` is the only code that opens a bookmark. `ScopedAccess` ends the access it opened.
- A command that must show the owner what it found first conforms to `PreparingProvider`: `CommandFlow` prepares, asks with the `AskSubject`, checks the gate again and runs.
- A file that leaves the phone, or is copied, passes `HealthFiles.requireNoHealth` first, on its URL and again on the open handle.
- A streamed gateway reply ends normally only when it sent exactly the length it stated. Anything else throws `GatewayReplyCutOff`.
- iOS is asked about an ability through `IosAccessAsker`, which waits until Receptor is active and says whether iOS refuses. Turning a switch on, connecting an agent with a question’s ability and `OpenAccessRound` use it. Only an agent's command asks through `IosAccessCheck`. The rules are `IosAccessVerdict` and `OpenAccessAsks` in core.
- `shared-files.json`, `file-links.json`, `activity-references.json`, `problems.json`, `access-asks.json` and `setup-progress.json` are kept by `VersionedFileStore`. Raise the content's `currentVersion` and add an upgrade step for a new shape. A new field that an older build can ignore is optional and keeps the version. It never saves over a file from a newer build.
- Every problem goes through `OwnerProblems.check`, the one door. The rule is `ProblemTracker` in core: add a kind to `ProblemConcern`, its facts to `ProblemFacts` and its words to `ProblemWords`, never a second notification path. iOS shows a problem's notification while Receptor is suspended, so it is scheduled for when it is due and cancelled by a later check. `ProblemConcern` keys are stored and don't move. Background App Refresh off is a calm Home card with no notification, and `shouldShowRefreshOff` hides it when the setting is restricted or Low Power Mode is on. A tapped problem opens Home. A view that shows an owner-opened sheet or dialog closes it in `onHomeOpening`.
- iOS gets its answer through the completion handler it passed, once and on the main thread. App and notification delegate methods are never `async`. A wait for a system callback goes through `FirstAnswer.wait`, because iOS can answer twice: a dropped socket answers a waiting send or ping again when it is cancelled. `SystemCallbackConventionTest` holds both rules.
- `RelayEndpoint.find` gives the sign-in page, control host and relay key. A Debug build reads `relay-stub.json` from the app's folder when it exists, so a simulator can test against a stub relay; Release builds never read it.
- Only a Debug build listens on port 8765 (`LocalHttpListener.startInDebugBuild`), for the simulator checks. Release, Device and AppStore builds take agents only through the Receptor address and carry no local network text, so nothing the owner sees may offer a local address.
- `ReceptorApple/Info.plist` holds `ReceptorAPSEnvironment`, `UIBackgroundModes` (`remote-notification` and `processing`) and `BGTaskSchedulerPermittedIdentifiers` for the photo index. Every other key is generated from `project.yml`. On iOS 27 simulators `simctl push` turns a content-available push into a background fetch, so the wake path is covered by `PushWakeTests`, not by `simctl push`.
- The `Device` configuration and `Receptor Device` scheme sign for a free personal team: bundle ids under `app.receptor.ios.dev`, the App Group `group.app.receptor.ios.dev`, no push entitlement and the real relay. `SigningTeam` holds what differs, and the personal team never registers for remote notifications. `DEVELOPMENT_TEAM` comes from the gitignored `DeviceTeam.xcconfig` or the command line, never from the repository. Debug and Release keep `app.receptor.ios`.
- Install only signed simulator builds. A build with `CODE_SIGNING_ALLOWED=NO` has no App Group, and the simulator deletes the group's folder when it replaces the app.
- Changes to contacts, events and reminders are planned in `ReceptorCore/Changes`: parse, preview, then commit with a recheck against the approved item. A `System*Source` only fetches, runs the check it is given, sets the fields and saves. A new change command needs a `changeKind`, an audit action and its rows in the preview.
- The welcome's questions live in `SetupQuestion` in core, one list: a new question is one entry with its ability and prompt. `SetupProgress` keeps the chosen question and app, so set-up continues at Connect after iOS ends Receptor. The welcome turns nothing on. An owner with an agent is set up (`OwnerState.isSetUp`), even if `hasFinishedWelcome` was never saved. The question's ability turns on with the agent's connection, in `OwnerState.planSignIn`, after its one iOS question and under the one Face ID. `SetupPrompt` picks what the owner asks next, and never a question whose ability was not shared. `OwnerModel.firstQuestion` keeps that question on Home until an agent first reads something (`ActivityEntries.isAnswer`), then the saved progress is cleared. `FullAccessAsk` is the one line shown before iOS asks for Full Access.
- Apple Health rules live in `ReceptorCore/Health` and `HKHealthStore` is touched only in `Capabilities/Health`. Say "Apple Health" to the owner, never "HealthKit". A health value goes in the reply and nowhere else: build log and Activity text with `HealthAuditLine`, and write files with `writeHealth`. An average, change or chart comes from `HealthSummaries`, and its words from `HealthSummaryText`. Adding a type changes `HealthType`, `HealthStoreTypes`, the consent text in `HealthCopy` and the purpose strings together, and needs a new `HealthConsent.currentVersion` so the owner is asked again.
- Updates keep the owner's data. `owner.json` carries a `version`. `OwnerFile.oldestVersion` is the oldest one Receptor reads, and `upgradeSteps` is empty while it equals `currentVersion`. A change to the shape raises `currentVersion`, appends one step to `upgradeSteps`, keeps the fixture of the version before in `Tests/Vectors/owner/`, adds one for the new version, and tests that `FileOwnerStore` rewrites the stored file at launch with every value kept. Never edit a shipped step. A file of any other version, or with none, is refused and stays where it is, never overwritten.

- The Receptor Paid scheme runs Release for development and archives AppStore for distribution. Both read the ignored PaidTeam.xcconfig through Paid.xcconfig. RECEPTOR_APS_ENVIRONMENT drives both the push entitlement and the token registration environment.
