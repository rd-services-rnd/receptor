# uikit

An Android library of the Compose parts Receptor's apps share.

| Package | Holds |
| --- | --- |
| `theme` | `ReceptorTheme`, colours, type, `Dimens`, shapes, motion, `Icon` and `Glyphs` |
| `control` | Buttons, `Pill`, `Chip`, `ReceptorSwitch`, `TextLine`, and `FieldFrame`, which gives an Android view the look of a text field |
| `page` | `Page`, `TopBar`, section labels, groups, rows, banners, steps, fields and `AppIcon`, which reads an app's icon off the main thread |
| `sheet` | `Sheet`, `ConfirmSheet`, `ConfirmDialog` and `rememberResumeCount` |
| `fingerprint` | `FingerprintPrompt`, the only place that builds a `BiometricPrompt`; `FingerprintAttempts`, which holds one attempt at a time; and `rememberFingerprint` with its problem sheet |
| `touch` | `CoveredTouches`, which ignores touches while another app covers the window, and its notice |

Rules here. A Material part is used before one is drawn here. A part that needs `BrokerApp`, a stored key, a route or the word "agent" stays in its app. `uikit` depends on `core` only. Its manifest is empty.

A page that builds its own layout puts `pageColumn` on what it scrolls, or `pageListPadding` on a lazy list, so it stays inside the shared width and clear of the cutout.

`ConfirmDialog` asks a short question or shows a short notice. Anything that asks for a fingerprint, gives an agent more access, or shows fields or choices stays in `ConfirmSheet`. Both answer once through `SheetTapGuard`. A dialog is its own window, so one opened from a protected page passes `securePolicy` and `ignoreCoveredTouches` itself.

A fingerprint attempt ends on success, dismissal, a new request, or when its page stops or closes. Nothing can answer it or try it again after that.

Each page activity uses `Theme.Receptor` from `res/values/themes.xml`. Each app wraps `ReceptorTheme` once and passes in its own log. The base app does this in `BrokerTheme`, which also records when an answer button becomes ready through `LocalOnArmed`.

The base app's `PictureInstrumentation` compares every part with its saved picture. Unit tests run with `./gradlew :uikit:testDebugUnitTest` from `apps/android`.
