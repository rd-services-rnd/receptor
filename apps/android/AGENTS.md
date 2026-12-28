# apps/android

The Android app and everything built into it. This folder is the Gradle root: every `./gradlew` command for the app runs here. The commands are in the root `AGENTS.md` (Commands).

## Installed apps

| Gradle project | Application ID | Installed label | Primary role |
| --- | --- | --- | --- |
| `:broker` | `app.receptor.broker` | Receptor | Owner controls, policy and connection hosting |
| `:runtime` | `app.receptor.runtime` | Receptor Code | Egress leases for offline sandboxes |
| `:modules:screen` | `app.receptor.module.screen` | Receptor Screen | Accessibility and screen actions |
| `:modules:pin` | `app.receptor.module.pin` | Receptor PIN Unlock | Sealed PIN storage and release |
| `:modules:sms` | `app.receptor.module.sms` | Receptor Texts | Text queries, sending and receipt |
| `:modules:places` | `app.receptor.module.places` | Receptor Places | Geofences and background location tracking |
| `:sandbox` | `app.receptor.sandbox.<slot>` | Receptor Sandbox (offline 1) through (offline 4) and (online 1) through (online 4) | One agent’s processes per slot |

Slot IDs are `offline1` to `offline4` and `online1` to `online4`. See the [provider map](modules/AGENTS.md) for declarations, entry points and tests.

`broker/connection/BrokerConnectionHost` hosts the MCP server and the Receptor address.

## Shared code and tools

- `:modules:screen`, `:modules:pin`, `:modules:sms` and `:modules:places` depend on `:core` and compile the sources in `modules/shared/`. They also depend on `:uikit`.
- `core/`, `shell/` and `server/` are JVM libraries. `androidkit/`, `shellkit/` and `uikit/` are Android libraries. Each has its own guide.
- `cli/` holds the Go command. `native/` builds the bundled tools. `shellkit` packages both for the sandboxes.

A new worktree needs `local.properties` here with `sdk.dir=<path to the Android SDK>`. Git ignores it.

`gradle.properties` holds the Gradle settings, `receptor.repository` and `receptor.relayNarrowKey`. The relay's tests and the convention tests read `receptor.repository` from it, and `conventions/gradle.properties` keeps the same Gradle settings.

`-Preceptor.abi=x86_64` builds the `receptor` command for an x86_64 emulator.
