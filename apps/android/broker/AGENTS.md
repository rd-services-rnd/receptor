# broker

The Receptor app. It holds every dangerous permission, hosts the MCP server, runs `receptor` commands, asks the owner, keeps the audit log, and draws the owner's UI.

- `ui/`: Compose. `Nav.kt` routes, `BrokerTheme.kt` sets up the shared theme, and `UiHelpers`, `BrokerTopBars`, `StateHeader` and `Mark` hold parts only this app draws. Buttons, rows, pages, sheets and tokens come from `uikit`, `uikit/sheet/ConfirmSheet` is used for every confirm sheet, and `uikit/sheet/ConfirmDialog` for a short question that needs no fingerprint.
- `ui/screens/` groups screens by navigation area in `home`, `activity`, `connect`, `agent`, `abilities`, `settings` and `setup`. `connect/Gateway.kt` is the only hosted-address screen: sign-in, confirmation, link code, progress and give-up. The Connect screens read `core/connect/ConnectClient`; `Nav.pushAddress` opens the address screen without stacking a second one.
- `ui/screens/module/` holds each module's one page: approval, its phone-wide settings, its agents and its app details. Every other page links to it.
- The `ui/screens/` root keeps `GrantActions.kt`, `RestrictedAccessSteps.kt`, `Setup.kt`, `SetupAbilities.kt`, `SetupFlow.kt`, `SetupShare.kt`, `ShareAbility.kt` and `HiddenAppsScreen.kt`. `SetupShare` calls `hideFromAgents` in `HiddenAppsScreen.kt`.
- `commands/` registers and runs commands, checks admission and records command results. It also provides help, status and permission commands.
- `storage/` holds the database, schema version, preferences and audited writes. Upgrade steps live in `upgrade/`.
- `abilities/` reads what Android grants each ability and turns several on with one fingerprint (`Abilities`, `AbilityGroup`, `GrantFacts`, `AbilitySwitches`, `AbilityStatusText`, `GrantStepText`, `GrantRefusals`, `CallGrantRequests`).
- `agents/` holds who is calling and each agent's permissions: owner permission writes, pauses, access keys and the caller's peer lookup (`OwnerPermissions`, `OwnerPermissionWrites`, `OwnerPermissionSandboxWrites`, `AccessCheckIns`, `AgentPauses`, `AgentWrite`, `CallingAgent`, `Access`, `AccessKeys`, `PeerLookup`).
- `risk/` holds the owner's risky switches and the guards over them (`Risks`, `DenyList`, `Guards`, `OwnScreenGuard`, `ScreenShotGuard`, `SiteRules`).
- `apps/` opens, lists and acts in other apps and launches intents (`AppGate`, `AppCommands`, `AppAccess`, `AppLabels`, `AppRemovalText`, `AppStanding`, `ActivityIntent`, `ApprovedActivity`, `Intents`).
- `screen/` runs `receptor screen` commands and reads the screen through the Screen module (`Screen`, `ScreenAccess`, `ScreenActions`, `Selectors`, `ScreenMemory`, `ActingPill`).
- `pin/` lists the PINs saved in PIN Unlock, enters app PINs and unlocks the lock screen.
- `phone/` handles camera requests, content, files, location, notifications, sensors, texts, updates and usage.
- `connection/` hosts connections, starts and stops them, answers the server's requests (`BrokerRpc`), streams commands and reports diagnostics.
- `remote/` handles dashboard health, relay selection, hosted sign-in, link codes and web addresses.
- `modules/` discovers and connects to installed modules and makes reviewed guides available to agents.
- `approval/` handles requests, signing, the foreground prompt queue, outbound commands and the request screen (`Detail`, `Countdown`, `Answers`, `Gone`, `RanOut`). `ApprovalActivity` stays in `app.receptor.broker`, because the manifest names it.
- `shared/` holds the photos, folders and files the owner picked: the stored list (`SharedFilesStore`), Android's read grants (`PickedUris`), reading a picked folder (`DocumentPlace`), the owner's changes (`SharedFilesOwner`) and agents' requests (`OwnerFileRequests`). Its rules are in `core/shared` and its pages in `ui/screens/files/`.
- `health/` holds Health Connect commands, access checks and record conversion.
- `sandbox/` manages sandbox assignments, preparation, home moves, usage and Code runs.
- `events/` holds the event journal, commands, schedules and triggers. Manifest receivers stay in `app.receptor.broker`.
- `activity/` builds the phone and dashboard Activity feeds and formats audit entries. `activity/items` remembers, reads and opens what an entry touched; links' ends are kept in `remote/ActivityLinks`.
- `problems/` finds what stops agents or needs the owner and tells them once (`ProblemFacts`, `ProblemWords`, `OwnerProblems`). `core/problems/ProblemTracker` decides when: a problem must last two minutes, is told once, and is told again only after it was really fixed. A Home card and its notification take their words from `ProblemWords`, and the status notification names a problem that stops every agent.
- `notify/` builds and posts notifications. Android binds to `NotifListener` in `app.receptor.broker`.
- Commands: `BrokerCommands` registers them; each lives beside the Android feature it uses (`Screen`, `Health`, `Outbound`, `Unlock`, `ScreenPin` and so on).
- Guards: `AppGate` (may an agent act in this app), `DenyList` (hidden apps), `Risks` (owner switches), `HealthConnectGuard`, `Redact` hook.
- Health commands open `HealthAccess`, which allows a type only when the owner chose it and Health Connect still holds it (`core/abilities/HealthChoice`); no health command reads Health Connect's grants directly.

Who is calling over Binder comes only from `PeerLookup.find(uid)` (reached as `app.peers`): the one package Android lists for the uid must be Receptor Code (`BrokerApp.FRONT_SHELL_PACKAGE`) or a sandbox (`app.receptor.sandbox.offline1` to `offline4`, `online1` to `online4`, from `core/sandbox/SandboxSlot`), signed with Receptor's certificate. `SandboxRemovals` drops a removed sandbox's grants, jobs and assignment. `FRONT_SHELL_PACKAGE` is used only where the broker means Receptor Code: its installed build, its module, its permissions and doctor.

`SandboxPreparation` records which assignment each slot's home was prepared for (`SandboxPreparationStore`). Broker-side first access and moves must go through this gate. A new assignment wipes the home once and then marks it. While homes are held and the store isn't tracking them, it refuses and leaves the files alone. Never wipe a home because a marker is missing from an untracked store.

The assignment, retiring-slot and kept-slot records belong to `SandboxAssignmentStore`. `SandboxAssignments` assigns one installed slot per code-running connection, waits for a stop acknowledgement before reuse, plans a move (`core/sandbox/SandboxPlan`), reserves a slot while it is set up and switches an agent to a slot together with its mode. Sandbox grants and file links are scoped to that assignment.

Use `SandboxSetups` to move homes before committing mode changes. `SandboxLeaving` retains kept homes until Android confirms removal.

Turning on several abilities with one fingerprint, from the Share sheet or Setup, goes through `AbilitySwitches.askToEnable`, reached through `OwnerPermissions`.

Use `PeerLookup` to check the package, uid and certificate for each sandbox. Only the owner installs APKs. Open Android App info for removal.

PINs are sealed and stored in the PIN Unlock app (`modules/pin`, `PinSeal`), which types them straight into Receptor Screen. `ScreenPinEntry` finds the place and introduces the two apps (`ModuleClient.typePin`), so the broker never holds a PIN.

Tests: `./gradlew :broker:testDebugUnitTest` from `apps/android` (needs the Android SDK). UI, lifecycle and accessibility changes are checked on a device or emulator.

`PictureInstrumentation` draws every kit part and the main screens from fixed data and compares each with its saved picture, pixel for pixel. Kit, sheet and screen pages are in `src/debug/.../gallery`, approval pages in `src/androidTest/.../gallery`, and saved pictures in `src/androidTest/assets/pictures`. Each page has four looks (`PictureLook`): light and dark, at normal and double text size. The screens have two more: a wide tablet and a phone on its side. The pictures match only the emulator image named in `emulator-image.txt`, so save them from CI: when a check fails, `device-checks.yml` uploads the new pictures and the changed pixels as `changed-pictures`. Look at them, then copy the new pictures over the saved ones. The parts that take and compare pictures are in `uikit/src/deviceCheck`, compiled into each app’s `androidTest`. Leave out a page that shows the time, the build or the countdown, because it can't stay the same between runs.

Screen Binder calls use `ModuleClient` with the approved endpoint from `InstalledModules`. The Screen APK owns accessibility traversal and dispatch. The broker reads typed facts through `ScreenAccess`, and admits acts through `AppGate`. Code group discovery and review go through `ModuleApproval`, `ModuleScanEvaluator` and `InstalledModules.findSlotEndpoint` (enforcing `core/modules/CodeSlotRules` and collapsing a Code runtime and its valid slots into one row in `ModuleSettings`). Code runs bind commands through `CodeAttachBinder` / `CodeRunAttach` (`open_command`, code 4 on `app.receptor.IAttach`), through `SocketCommandStream` and `CommandAdmission`, rejecting a hello that says who is calling, recognising local preflights from `argv`, pausing run-lifetime accounting during owner waits, and closing active streams immediately when the run ends or is revoked.

`Db` opens `broker.db` at `BrokerSchema.VERSION` and upgrades an older one through `upgrade/BrokerUpgrade`, one named step per version, planned by `upgrade/BrokerUpgradePlan`. It refuses a database that's too old, newer or missing a step, and never wipes one. Each version it can open has a fixture in `src/test/resources/schema-fixtures`, which `DbUpgradeInstrumentation` opens. How to add a step: `docs/data-upgrades.md`.

Audit checks use `auditCheck.verifyAndStore`; only its `BrokerApp` callback writes `LOG_CHECK`. Audit-table reads live in `SqlAuditStore`.

All broker notification construction, posting and cancellation use `BrokerNotifications`. Request, trigger and unlock identifiers come from `core/notifications/NotificationIds`.

Fingerprint prompts use `uikit/fingerprint/FingerprintPrompt`, reached by `ui/BrokerFingerprint` (`rememberFingerprint`) for owner settings and by `ApprovalActivity` for signed approvals. Error policy lives in `core/approval/FingerprintError`; preflight, retry and signing stay with their existing flows.

A screen refreshes when the owner returns to it through `rememberResumeCount` in `uikit/sheet/ResumeCount.kt`. `LifecycleResumeEffect` stays for work that must stop when the screen pauses, as in `HoldPairingWindow`.

`openIntent` tries the intents it is given and nothing else, so a link or a share sheet that nothing can open does nothing. `openIntentOrAppInfo` adds Receptor's own App Info as the last resort, for pages about Receptor's own settings.

`ConfirmSheet` scrolls its body and keeps its buttons in view, answers once (`SheetTapGuard`), runs an action that keeps the sheet open once until the screen resumes (a fingerprint action asks again on each tap until the sheet is answered), and dismisses before it runs the action so an action that opens the next sheet is not cleared by the dismissal. A body that scrolls itself passes `hasOwnScroll = true`, because a scroll inside a scroll collapses its weighted children. `Sheet` pads for the keyboard.

`TextLine` takes `onDone`: the keyboard's Done closes the keyboard and then runs it, so a sheet's primary action follows from Done (`ImeDone`). Without `onDone`, Done only closes the keyboard.

Launcher labels use `listLauncherAppLabels` in `AppLabels.kt` and `core/apps/AppLabels.listLauncherLabels`. Launcher activity labels deliberately stay distinct from application labels; duplicate removal, hidden-app filtering and sort order are shared there. Every list of launcher apps (`listLauncherAppLabels`, `listPickableApps` for `AppPicker`, `DenyList.listInstalled`) reads the launcher through `listLauncherActivities`, and labels outside the launcher list come from `BrokerApp.labels`.

Ability access is read once into `GrantFacts` by `Abilities.getGrantFacts`; `Abilities.toGrants` and `Abilities.toStatus` are pure over those facts, and `listNeedingAccess`, `listUsable` and `toAgentLine` take the facts and the owner's choices. Screens read the facts once and pass them down.

Every screen that asks Android for access an ability needs plans the next step with `Abilities.findNextGrant` (over `core/abilities/GrantPlanner`) and runs it through `ui/screens/GrantActions`, which opens App info for a permission Android refuses without asking. The blocked permissions are shared in `app.grantRefusals`. A part Receptor Code hasn't reported is a `NextGrant.Check`, never a finished state.
