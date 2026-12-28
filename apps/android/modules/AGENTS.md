# Android providers

Start with the provider’s `src/main/AndroidManifest.xml`. Its module service points to `@raw/module`. Static declarations live in `src/main/res/raw/module.json` under the listed project. For each sandbox variant, `sandbox/build.gradle.kts` runs `GenerateModuleDeclarationTask` to write `raw/module.json` in the generated resources.

| Project and package | Interface and declaration | Manifest entry points | Core contract | Broker caller | Tests in src/test |
| --- | --- | --- | --- | --- | --- |
| [screen](screen/) · `app.receptor.module.screen` | `screen/1` static | `ScreenModuleService`, `ScreenService` | `core/modules/screen` | `ScreenAccess` | `ScreenDeclarationTest`, `ScreenTypingTest` |
| [pin](pin/) · `app.receptor.module.pin` | `screen.pin/1` static | `PinModuleService`, `PinActivity` | `core/modules/pin` | `ScreenPinEntry`, `SavedPins` | `PinDeclarationTest`, `PinStoreTest`, `PinFormTest`, `PinSavingTest` |
| [sms](sms/) · `app.receptor.module.sms` | `texts/1` static | `TextsModuleService`, `TextsSettingsActivity`, `SmsReceiver` | `core/modules/texts` | `TextsAccess` | `TextsDeclarationTest`, `TextsPermissionsTest`, `SmsQueryTest`, `SmsWatchTest` |
| [places](places/) · `app.receptor.module.places` | `places/1` static | `PlacesModuleService`, `PlacesSettingsActivity`, `PlacesReceiver` | `core/modules/places` | `ModuleClient.watchPlaces` | `PlacesDeclarationTest`, `LocationAccessTest` |
| [runtime](../runtime/) · `app.receptor.runtime` | `code/1` static | `CodeModuleService` | `core/modules/ModuleInterface`, `core/sandbox/CodeRuntimeCall` | `modules/ModuleClient.callLease` | `CodeDeclarationTest`, `CodeModuleServiceTest` |
| [sandbox](../sandbox/) · `app.receptor.sandbox.offline1`–`offline4`, `online1`–`online4` | `code/1` slot, generated | `SandboxModuleService` | `core/modules/CodeSlotRules`, `core/sandbox`, `core/wire/CodeAttach` | `CodeSandboxes` | `SandboxDeclarationTest`, `SandboxDispatchTest` |

Follow Screen, PIN, Texts and Code runtime calls through `broker/modules/ModuleClient`. The folder and CLI command use `sms` (`receptor sms`). The Binder types use Texts and the interface is `texts/1`.

Code has one runtime and eight slots in the same approval group. The broker reaches the assigned slot through `androidkit/SandboxClient`.

[shared](shared/) contains `BrokerCaller` and `RemoteModuleCallback`. Each provider APK, including runtime and sandbox, compiles these sources directly. There is no separate Gradle project for them.

A provider that depends on `uikit` removes what its libraries would add to the merged manifest: a permission, a start-up provider and an exported receiver. `AddOnManifestConventionTest` checks this. Screen and PIN ask for the fingerprint through `rememberFingerprint`, which ends the attempt when the page stops.

PIN digits stay in the two Android fields of `PinBox`. They never enter Compose state, saved state or a callback. `PinSaving` reads them only after the fingerprint succeeds. Digits are validated through `core/screen/SavedPin.find` and sealed by `PinSeal`, for the lock screen and for apps alike.

`PinPictureInstrumentation` compares PIN Unlock’s pages with saved pictures in `pin/src/androidTest/assets/pictures`, as the base app’s `PictureInstrumentation` does. Screen, Texts and Places each have their own `PictureInstrumentation` that does the same. See the [broker guide](../broker/AGENTS.md).

See the [module contract](../../../docs/module-spec.md) and [Android project map](../AGENTS.md).
