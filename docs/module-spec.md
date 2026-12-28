# Receptor module specification

This is the exact contract between Receptor on Android and its optional apps. It's for people writing or changing a module. [Modules](modules.md) explains what they are and why they exist.

In this document, "the base app" is Receptor itself (`app.receptor.broker`), and "the owner" is the person whose phone it is. The [machine-readable contract](../protocol/modules.json) names and numbers every field and call. Calls between the apps use [Binder](https://source.android.com/docs/core/architecture/ipc/binder-overview), Android's way for one app to call another.

## Rules for modules

1. The owner turns on an installed module with the fingerprint. The base app pins the module's signing certificate on approval. The same approval applies to Receptor's own modules.
2. Declare what the module provides in an APK resource that the base app can read without running it. The base app uses only the interfaces and abilities the owner approved.
3. A module serves calls from the base app. It never binds one of the base app's services, sends it a broadcast or opens a connection to it. It can use a callback passed in a call while that callback is live.
4. A module receives only the arguments for its work. The base app holds the agent's identity and tokens, the conversation, Activity and data from other abilities.
5. The base app applies the agent's mode, `AppGate`, the owner's approvals and the audit log before it delegates an act. It records outbound or irreversible acts in Activity even when the owner enables them without a prompt.
6. The base app treats module replies and events as untrusted. It parses typed values at the boundary, caps their size, taints the session when it reads the module's words and applies `Redact` before exposing those words.
7. The owner can revoke a module. Android can remove it. The base app drops its abilities, watches and calls and keeps its stored settings.

## Discovery

Export a service with intent action `app.receptor.action.MODULE`. Set the service's `android:permission` to `app.receptor.permission.BIND_MODULE`. The base app defines this signature permission and uses it to bind. Add service meta-data named `receptor.module` with `android:resource` pointing to the raw declaration, such as `@raw/module`. The base app declares an intent query for the action. The module declares a package visibility query for `app.receptor.broker`.

The base app calls `PackageManager.queryIntentServices(Intent(action), PackageManager.GET_META_DATA)`. It checks each service's export flag and required permission. It reads the resource ID with `ServiceInfo.metaData.getInt("receptor.module")` and opens it with `PackageManager.getResourcesForApplication(serviceInfo.applicationInfo).openRawResource(id)`. It reads at most one byte beyond the declaration cap and decodes strict UTF-8. It rejects missing or unreadable resources. It rescans at startup, after package additions, replacements and removals, and when the module settings screen resumes. It binds an approved service with the discovery action and an explicit component. A service serves one descriptor. A module with Screen and Texts uses a separate service and declaration for each descriptor, with the same module id. The base app combines the declared scope of the approved services, including what they require. Ability ids are unique within that combined scope, and no service may require an interface another of them serves.

On every incoming transaction, a module does these checks before reading arguments or changing state.

1. Read `Binder.getCallingUid()` in `onTransact` before clearing identity or dispatching work.
2. Call `PackageManager.getPackagesForUid(uid)`. Require exactly one package and require that it is `app.receptor.broker`. A module that also supports a fork accepts that fork's package too, and only with that fork's certificate.
3. Load that package's `signingInfo.apkContentsSigners` with `PackageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES)`. On API 33 and above, use `PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong())` for the flag argument. Hash each `Signature.toByteArray()` with `MessageDigest.getInstance("SHA-256").digest(bytes)`. Compare the complete current signer set to the trusted base-app signer set supplied with the module. Use the certificate of the base app's installed build for that trust configuration.
4. Require `PackageManager.hasSigningCertificate(packageName, digest, PackageManager.CERT_INPUT_SHA256)` for each trusted digest. The current signer comparison in the preceding step also makes this check current. The Android lookup accepts certificates from the signing lineage.

Refuse if any lookup fails or returns an empty signer set. Check the Binder interface token separately with `Parcel.enforceInterface`. [Android PackageManager](https://developer.android.com/reference/android/content/pm/PackageManager), [Android SigningInfo](https://developer.android.com/reference/android/content/pm/SigningInfo), [Android Binder](https://developer.android.com/reference/android/os/Binder).

## Declaration

Use one UTF-8 JSON object of at most 16,384 bytes and 16 nested objects or arrays, counting the root. Use unique property names in every object. Ignore unknown properties, including those in an ability. Known fields must have the specified type and cannot be null. Text limits count Unicode code points. Identifiers use ASCII.

| Field | Meaning and validation |
| --- | --- |
| `version` | Required decimal integer token. Use `1` for this declaration shape. |
| `id` | Required stable module id, shared by all APKs in a module. Use at least two dot-separated lower-case ASCII segments. Each starts with a letter and continues with letters or digits. Up to 128 characters. This is a declaration id. Android package names come from Android. |
| `interfaces` | Required list of 1 to 16 unique interface keys. Each is a lower-case ASCII name and a positive decimal major joined by `/`, up to 64 characters in all. A name is one or more dot-separated segments, each starting with a letter and continuing with letters or digits. The major has no leading zero and is at most 2,147,483,647. The base app can read unfamiliar keys. It routes supported keys only. |
| `requires` | Optional list of up to 8 unique interface keys, written as in `interfaces`. None may appear in the module's own `interfaces`. See [Requirements](#requirements). |
| `abilities` | Required list of up to 32 objects. Use an empty list when the module has no abilities to list. Each id is unique within this list. |
| `abilities[].id` | Required stable ability id, up to 48 characters. Start with a lower-case ASCII letter. Use lower-case letters or digits, with single hyphens between segments. |
| `abilities[].title` | Required non-blank owner-facing title, up to 80 code points. The base app quotes it. |
| `abilities[].description` | Required non-blank owner-facing explanation, up to 240 code points. The base app quotes it. |
| `abilities[].interface` | Required key from `interfaces`. |
| `abilities[].tier` | Required. From lowest to highest, `read`, `act` and `outbound`. This is the highest tier the owner approves for the ability. Each standard call uses its fixed tier. Route agent calls only at tiers covered by an approved ability on that interface. Base app cleanup follows the lifetime of the binding. |
| `slot` | Optional sandbox slot key, from `offline1` to `offline4` or `online1` to `online4`. A declaration with this field must list `code/1`. Leave it out on the Code runtime APK. |

Titles and descriptions occupy one line. They exclude U+0000–U+001F, U+007F–U+009F, U+2028 and U+2029. The byte and depth caps also apply to unknown fields.

### Optional settings

A provider may declare up to 16 `switches`, 16 `grants` and one `settingsActivity`. Slot packages cannot declare settings. The activity is a fully qualified class name of at most 255 characters in the provider package. The module's page in Receptor opens it from a settings row. PIN Unlock’s page has a row each for the lock-screen PIN and app PINs instead. Texts and Places show which of Android’s permissions they hold and ask for the missing ones. Code declares none.

Each switch or grant starts with `id`, `interface`, `title`, `description` in that order. Use the ability text limits, with no leading or trailing whitespace or bidirectional controls. The interface must be declared by the same service. Each id occurs once per package.

- A switch ends with `level`. Screen can declare `passwords` at `high`, `settings` and `permissions` at `severe`, and `self_screens` and `self_approve` at `highest`. PIN Unlock can declare `unlock_pin` at `highest`. The base checks each level against its policy.
- A grant ends with `choices`, an ordered array of up to eight objects with `id` and `title`. Code can declare `code` with none, offline, online and `internet` with off, allowed_sites, any_site. The base validates the exact sequence before accepting labels.

### Example declaration

```json
{
  "version": 1,
  "id": "example.screen",
  "interfaces": ["screen/1"],
  "abilities": [
    {
      "id": "screen",
      "title": "Screen",
      "description": "Read the current app and act on its screen.",
      "interface": "screen/1",
      "tier": "act"
    }
  ]
}
```

The JVM parser tests read this code block.

The declaration hash is lower-case hex SHA-256 of the recognised fields as compact UTF-8 JSON. Use field order `version`, `id`, `interfaces`, `requires` if it isn't empty, `abilities`, non-empty `switches` and `grants`, then `settingsActivity`, `guides` ordered by topic and `slot` if present. Sort switches and grants by id and preserve the order of choices. Sort the keys in `interfaces` and `requires`, and abilities by id, in ascending ASCII order. Write each ability in the field order above. Use JSON escapes for quotes and backslashes and write the remaining permitted text as-is. Whitespace between JSON tokens, property order in the resource, ordering of sorted lists and unknown fields do not affect this hash.

## Approval, pinning and revocation

Settings shows Modules only while a module is installed. Each module has one page, built by the base app, that the owner approves on and then manages it from. Before approval it shows the module's own description, its Android permissions in plain words and any module it needs. App details holds the package, the signer digests, the interfaces and every permission name, with Android's own first. An app that asks for more than 256 permissions is refused. Risky switches start off and appear on the page once the module is on. The page says that the module is a separate app and that Receptor limits only what agents ask it to do.

The fingerprint approves the selected package and its scope. The base app records the package, its first install time, current signer digests, approval hash and approved scope and writes `module.on`. The base app keeps one provider per standard interface. A provider stays while its module stays on and valid. A newly approved module becomes provider only for interfaces that have none, unless the owner picks it in the approval sheet, which asks only when another module on the phone already provides the interface. When a provider turns off, is blocked or is removed, the module with the lowest package name that is on, valid and declares the interface takes over, or none does. The record stores the approved Android permissions and whether the module can use the internet, and an update that adds either needs approval again. For Code, the owner approves the runtime and available slot APKs as one group. The base app verifies the common module id and signer set and pins each member's package and declared slot. A different module id or a changed slot needs fresh approval for the affected declaration before any of its scope can be used. Treat duplicate slot claims within a group as ambiguous and leave that slot off.

On every scan and before every bind, the base app calls `hasSigningCertificate(packageName, pinnedDigest, CERT_INPUT_SHA256)` for each pinned digest. It requires an exact match with the current APK signer set from `signingInfo.apkContentsSigners`. A changed current signer set, including rotation through an APK v3 signing lineage, turns the module off and records `module.blocked`. It needs fresh fingerprint approval. Verify the pinned package again when the binding connects before sending it data.

Binder calls belong to a versioned interface. A new call that expands access must change the declared interface major or add a declared ability so the owner reviews it. Guide edits cannot signal new capabilities.

On a declaration change, keep only the scope that is both approved and still declared. An added ability, added interface major, added requirement, change of an ability's target interface or increase in its tier needs approval before use. For a tier increase on the same interface, calls within the old tier may continue. Removing an ability, interface or requirement narrows access. Edits to titles or descriptions alone change the hash and leave approved interface access in place. A declaration with settings needs a matching approved hash before those settings can be used. Compare against the approved declaration across updates. A removed and reintroduced item must still match its approved scope.

Turning a module off unbinds it, removes its commands and abilities, stops watches and writes `module.off`. Removal, reinstalling, the service losing its permission or export, and an update that adds Android access have the same effect. When the base app turns an on module off, it writes `module.off` by the system with the package and the reason. A module that is already off and meets a changed certificate becomes blocked without a `module.blocked` entry. The record stays. Reinstalling with the same signer offers to turn the module back on. Every package with a module record counts as one of Receptor's own screens, whatever its state, so an agent can read or act on it only under the same switches as Receptor's own screens. Modes are narrowed on read. Risky switches and sealed PINs stay stored and read as off when their provider is off. An interrupted call ends with `unavailable` and exit 69. An irreversible call may already have taken effect when a reply goes missing. The base app does not retry it automatically.

## Requirements

`requires` names interfaces, not packages, so any module that serves the interface satisfies it. It grants no access. Modules never talk to each other and the base app binds nothing new: it makes every call itself.

1. A module turns on only if each interface it requires has a provider that is on. Otherwise its page says what is missing and nothing is approved. The page shows each requirement and the module that handles it.
2. A chain is at most three modules: A requires B, which requires C, which requires nothing. The base app follows each requirement through the current providers and refuses an approval that would make a longer chain, or one that leads back to where it began.
3. When a provider turns off, is blocked, is removed or stops serving the interface, another module that is on takes over first. If none does, each dependent turns off and the base app writes `module.off` with the reason `missing-requirement`, down the chain, one entry each. The same happens to a module whose chain a takeover would leave looping or longer than three. The sheet lists the dependents before the owner turns a provider off.
4. Nothing turns back on by itself.
5. An update that adds a requirement needs approval again. Until then the module keeps the requirements the owner approved and still declares.

## Binder calls

For Screen, PIN Unlock, Texts and Places, transact synchronously with flags `0`. Write the interface token with `Parcel.writeInterfaceToken`, then a non-null JSON object with `writeString`, then a callback with `writeStrongBinder` when the call takes one. `{}` is the argument for a call with no JSON fields. Reject unexpected Parcel data. The service writes `writeNoException()` and an integer status. Status `1` is accepted and is followed by the specified JSON reply as a string, including `{}` for an empty reply. Append any reply descriptor with `writeFileDescriptor`. Status `0` is refused and is followed by `{"reason":"..."}`. A rejected caller or interface token may receive a security exception. Read descriptors with `readFileDescriptor`. Each side closes its copies when it has finished with them.

The machine-readable contract uses `?` after a type for an optional field. A field whose type includes `null` is present and can be null. Integers have no fractional part. Treat the JSON as UTF-8 for size checks. For Screen, PIN Unlock, Texts and Places, cap requests at 65,536 bytes and replies at 131,072 bytes, including JSON syntax. Refuse a reply that cannot fit its cap. Closed descriptors, bad replies, binder death and unknown transaction codes make the call unavailable. Use `linkToDeath` to drop calls and watches for a dead peer.

Allow 10,000 ms to bind and 5,000 ms per call unless the call specifies a different deadline. The host bounds how long it waits for a remote call. It closes its descriptors and drops the call and any late reply on expiry. Modules stop pending work when the call's deadline expires. Where Android has already accepted an irreversible act, timeout ends the wait. It cannot recall the act.

| Refusal | Meaning | Exit |
| --- | --- | --- |
| `invalid` | Bad or oversized arguments, or an invalid combination of fields. | `USAGE` |
| `moved` | The admitted app or snapshot is no longer current. No act was dispatched. | `FAILED` |
| `not-found` | No matching target. | `FAILED` |
| `ambiguous` | More than one target matches without a requested match number. | `FAILED` |
| `failed` | The platform could not complete the request or the result could not fit. | `FAILED` |
| `busy` | The module is serving another call and cannot admit this one. | `RETRY_LATER` |
| `unavailable` | The module or required Android service or permission is absent. | `UNAVAILABLE` |
| `timeout` | The call exceeded its deadline. | `TIMEOUT` |

### `screen/1`

Use descriptor `app.receptor.IScreenModule`. The base app keeps `AppGate`, the deny list, `OwnScreenGuard`, redaction, password and Health Connect checks, approvals, the stop action and risky switches. The module compares the front package with the admitted `package` immediately before an act. It refuses with `moved` when the package differs or when a target refers to an expired snapshot. Resolve a node against the window and package used for admission. Fail closed on a window change between resolution and dispatch. Apply the same package check during targeted reads and waits. Return nodes from the admitted app and, on an opted-in snapshot, from the input method.

A point holds integer `x` and `y` in display pixels, with the origin at the top left. Bounds hold integer `left`, `top`, `right` and `bottom`, with exclusive right and bottom edges. A node contains integer `id`, `parent` (another node's id or null for a root), `package`, `bounds`, and an array of `flags`. It may contain `text`, `desc`, `res`, `role`, `class`, `hint` and `labelFor`. `labelFor` is the id of the node this node labels, or null. The flags in the contract describe the accessibility node. List nodes in depth-first order, parents before children. Include at most 2,048 nodes and cap each node text field at 1,024 code points, with a 256-code-point cap on `class`. Keep whole nodes and valid parent references within the reply cap. Omit password text. Assign opaque `snapshotId` strings to the results of snapshot and selector calls. Integer node ids are positive and scoped to a snapshot. A node reference holds `snapshotId` and `id`. Expire references when their window changes or the base app unbinds. Never recycle ids within one snapshot.

Snapshot and screenshot replies include `windows`, with one entry per window on screen except the module's own acting indicator. Read the window facts in the same pass as the tree or the captured frame. Each entry contains integer `id`, window `type`, `package` (which can be null), boolean `active`, up to eight BCP 47 tags in `locales`, and up to 256 visible texts and descriptions in `texts`, each at most 1,024 code points. In a screenshot reply the admitted app's window entry also contains `fields`, one entry per editable or password node. Each field contains `res`, `class` and `bounds`. The resource id and class can be null and have the same length limits as on a node. The base app uses the facts to check for hidden apps, notifications, one-time codes, the input method's package and Health Connect. It applies these checks before returning content or acting on it.

A selector takes at least one of `text`, `contains`, `desc` and `res`. `text` and `desc` match whole strings ignoring case. `contains` matches a substring ignoring case. `res` matches the full resource id exactly. `role` narrows the match to that role. Combine supplied fields with AND. Selector strings are at most 256 code points. `nth`, if present, is a positive one-based index in traversal order. A match contains a `snapshotId` and the matched `node`.

| Code and call | Request and success reply | Refusal or deadline |
| --- | --- | --- |
| 1 `snapshot` | Read. Take `package` and optional boolean `keyboard` (defaults to false). Return `snapshotId`, `nodes` for the admitted app's window tree, and `windows`. With `keyboard: true`, also include the on-screen keyboard's nodes. Agent screen dumps use the default. | `moved` if the window's app changed. |
| 2 `press` | Act. Take `package`, `target` (a point or node reference) and `kind`. `tap` and `long` press a point or node. `scroll_forward` and `scroll_backward` act on a scrollable node. A node from an opted-in keyboard window is valid while that window is present and the admitted app's window stays active. Return `{}`. | `moved` for a stale target and `failed` if Android refuses the action. Scroll needs a node. |
| 3 `gesture` | Act. Take `package`, 2 to 32 `points` and `durationMs` of 1 to 60,000. Traverse the points in order as one stroke. Return `{}` after Android reports completion. | Deadline 61,000 ms. Use `moved` before dispatch and `failed` if Android cancels the gesture. |
| 4 `type` | Act. Take `package`, node-reference `target`, up to 4,096 code points of `text`, boolean `append` and optional boolean `secret` (defaults to false). Set the field text or append to it. Return `{}`. | `moved` for a stale target or `failed` for a field Android will not edit. |
| 5 `key` | Act. Take `package` and `key`. The keys are `back`, `home`, `recents`, `notifications`, `quick-settings` and `lock`. Return `{}` when Android accepts the action. | `moved` if the app changed. |
| 6 `wait_for` | Read. Take `package`, `selector`, `timeoutMs` of 1 to 60,000 and boolean `gone`. Return `match` when it appears, or `match: null` once a `gone` wait finds no matching node. | Deadline `timeoutMs` + 1,000 ms. Return `timeout` if the condition stays false or `moved` if the app changes. |
| 7 `find` | Read. Take `package` and `selector`. Return a match from the current window. | `not-found`, `ambiguous` or `moved`. |
| 8 `screenshot` | Read. Take `package`. Return integer `width` and `height`, `windows` with the admitted window's `fields`, and an FD carrying a PNG of the admitted app's window. Mask anything outside that window. Cap either dimension at 4,096 pixels and close the stream after at most 33,554,432 bytes. The host applies the same caps. | Deadline 10,000 ms including the stream. Use `moved` for a window change or `failed` if capture is refused or the PNG cannot fit. |
| 9 `front_app` | Read. Take `{}`. Return the front `package`, or null if no app is in front. | `unavailable` if the platform cannot report the front app. |
| 10 `show_acting` | Act. Take `active: true`, the admitted `package` and a callback. The optional `agentName` is a single line of up to 64 code points from the authenticated connection, for display only while active. Treat this agent-chosen name as untrusted. Strip hidden characters and use a generic label if the result is empty or the name is absent. The stop action uses the original callback. Return `{}`. With `active: false`, pass a null package and null callback to dismiss it. Dismissal is host cleanup. | `moved` before showing on the wrong app. `acting_stopped` reports that the owner pressed stop. |
| 11 `watch` | Read. Take `{}` and a callback for `front_changed`. Return `{}`. A null callback clears the watch. | `unavailable` if the Android service cannot watch. |
| 13 `prepare_pin` | Act. Take `package`, a `field` node reference and ordered `keys` references from the same keyboard snapshot. Return `{}` followed by a single-use Binder. | Refuse a changed target. |
| 14 `open_capture` | Act. Take `{}` followed by a typed, immutable, one-shot activity PendingIntent created by the broker. Send it once and return `{}`. | Reject missing or invalid intents. The broker cancels the intent when the call ends. |
| 15 `open_activity` | Act. Take the admitted `package` (or `android` for an unresolved system chooser) followed by the same kind of one-shot activity PendingIntent as `open_capture`. Send it once and return `{}`. | Check the current window and refuse avoided destinations. The broker cancels the intent when the call ends. |
| 16 `setup_status` | Read. Take `{}`. Return integer `version` (1) and `avoidList`: `saved`, `not_saved` or `unreadable`. Answer it without the accessibility service, and while Screen refuses control. | It names no app and never authorises control. When Screen doesn’t answer it, the base app treats setup as unknown. |

With `secret: true`, pass the text only to Android's field action. Keep it out of storage, logs, replies, callbacks and errors. After the action, whether it worked or not, drop every cached snapshot and Android's node cache. Later reads are not filtered: the caller masks the field it typed into.

### `screen.pin/1`

Use descriptor `app.receptor.IPinModule`. PIN Unlock is `app.receptor.module.pin` and requires `screen/1`. It stores its PINs privately, sealed with a hardware-backed key. The base app reads the screen and acts through the approved Screen provider. PIN Unlock sends the digits directly to the one-use Screen target.

The base app can open the lock-screen PIN page. It starts the declared settings activity with the string extra `app.receptor.extra.PIN_PAGE` set to `lock_screen`. PIN Unlock reads the extra only when the page was opened through that activity, which needs Receptor’s signature permission. Any other value, or the launcher icon, opens the list. The extra picks a page and saves nothing. A provider that doesn’t know it shows its list.

| Code and call | Request and success reply | Refusal |
| --- | --- | --- |
| 1 `find_pin_place` | Act. Take `package`, `nodes` from a Screen snapshot with the keyboard included and `windows`. Return the target `field` as a Screen Field, `keys` as node ids scoped to that snapshot, the owner's `label`, boolean `ask` and opaque `place`. | `not-found` if the target has no saved PIN or has no suitable place. |
| 4 `forget_pin` | Act. Take `target`, a package name or `lock_screen`. Delete the saved PIN and invalidate its places. Return `{}`, including when the PIN was already absent. | `failed` if the PIN could not be deleted. |
| 5 `list_pins` | Read. Take `{}`. Return `pins`, a list of at most 128 entries with distinct targets, in order. Each entry has a `target` (a package name or `lock_screen`) and a boolean `ask`. It never returns digits or labels. | `failed` if the PINs could not be listed, including when more than 128 are saved. |
| 6 `type_pin` | Act. Take `place` followed by the Screen Binder. Return `{}` after entry. | A failed hand-off consumes the place. |

`place` contains 1 to 64 ASCII letters, digits, underscores or hyphens. It expires after 30 seconds and can be used once. The label is non-blank, on one line, and at most 80 code points. `keys` holds all ten digit nodes in order from 0 to 9 for keypad entry, or is empty for text entry. The order is independent of the saved PIN. For a lock-screen lookup `package` is System UI and `ask` is always false. The base app uses the agent's `unlock_pin` switch to decide whether to type or wake and ask the owner. Turning the switch off calls `forget_pin` with `lock_screen`. If PIN Unlock is unavailable, the broker records the failure and the switch stays off. App PINs ask for fingerprint approval on every use by default.

The base app lists the saved PINs to work out the risk level, `receptor status` and the hidden-apps screen. It treats a list that is invalid or over the limit as unreadable, not as empty, and counts only app targets as saved app PINs.

Screen returns only placement data for a keyboard snapshot. The broker checks the placement and app admission, holds other reads and actions during entry, and masks the field afterwards. It forwards the capability to the same approved PIN provider. A missing capability or an unsupported call stops entry.

Screen accepts one synchronous `type` call (code 1 on `app.receptor.IPinSink`) from the signed PIN Unlock uid before the preparation deadline. The request is `{"pin": "string"}` and the reply is `{}` with the transport status. Screen checks the window and matched field before each action. Avoided apps and secure windows always block entry. Secure-window and password-field pauses still need a real-phone check.

### `texts/1`

Use descriptor `app.receptor.ITextsModule`. The base app keeps people limits, approvals, audit, redaction, recent codes and the event journal. The module uses Android's SMS permissions. It reports `unavailable` when it lacks the required permission. An address is 1 to 64 code points. A message body is at most 4,096 code points.

| Code and call | Request and success reply | Refusal or deadline |
| --- | --- | --- |
| 1 `send` | Outbound. Take `to` (one resolved destination) and non-empty `body`. Submit the SMS once through Android, using the default SMS subscription, with a sent result requested for every part. Return `{}` only when Android reports `RESULT_OK` for every part. This reports that Android sent the text. Delivery has its own status. | Deadline 10,000 ms. Return `failed` if Android refuses submission or reports a failure for any part. Return `timeout` if a part has no sent result by the deadline: the text may have been sent. |
| 2 `query` | Read. Take `uri` under the `content://sms` authority with no embedded grant, query or fragment. Take `projection` of 1 to 32 unique column names, nullable `selection`, `selectionArgs`, integer `limit` of 1 to 100 and optional nullable `sortOrder`. A `sortOrder` is up to 32 comma-separated terms, each a column name with an optional `ASC` or `DESC`, and nothing else. Bind arguments through the provider; an absent selection has no arguments. Return `rows` as an array of objects keyed by the requested columns, with string or null values. Limit a cell to 4,096 code points and return only whole rows within the byte cap. | `invalid` for unsupported URI, column, selection or sort order, `failed` on other provider errors. |
| 3 `watch` | Read. Take `{}` and a callback for `text_received`. Return `{}`. A null callback clears the watch. Emit one event per assembled incoming SMS, with `from`, `body` and the non-negative `receivedMs` in Unix milliseconds. | `unavailable` if the receiver cannot watch. |

### `places/1`

Use descriptor `app.receptor.IPlacesModule`. Call 1, `watch` (Act), replaces the complete set of background registrations. Send `fences` with unique positive integer IDs, coordinates in degrees and positive radii in metres. Send `everyMs` as the shortest authorised tracking interval (at least 60,000 ms) or null. Supply a callback unless there are no fences and tracking is off. An empty request with a null callback stops the watch. Success returns `{}`.

The provider needs precise and background location access. It keeps registrations in memory and drops them on unbind or callback death. Each `places_update` carries exactly one non-null value, a crossing for a registered ID or a tracked fix. The broker keeps names and connection IDs local and checks the current authorisation and registration before journalling.

### `code/1`

The Code runtime and its sandbox APKs implement this interface together. Receptor's runtime is `app.receptor.runtime` (discovery service `app.receptor.runtime.CodeModuleService`). The official slots are the eight packages listed under `slots` in [the sandbox contract](../protocol/sandboxes.json#L3). All members share declaration id `app.receptor.module.code` and the same signer set. Declarations for slot APKs identify their slot, and official slot packages must match their package name and internet flag in `SandboxSlot`. Only the slotless runtime provides `code/1` for feature and requirement selection. The owner installs the slot APKs through Android. The base app checks and binds the selected approved slot. It owns assignment, moves, kept files, storage limits and the caller behind each delegated `receptor` command.

For an offline slot with Allowed sites, the broker opens a lease with `open_egress_lease` (110). Send `slot`, `uid` and `assignment`, then the broker’s `app.receptor.IEgressHostCallback` Binder. An accepted reply carries the existing `app.receptor.IEgressCallback` Binder directly after the status. Pass it to the slot with `egress_attach`. Close with `close_egress_lease` (111), sending `slot` and `assignment`. The accepted reply is `{}`. Closing one assignment’s lease cannot close the lease of the assignment that replaced it.

The host callback takes its descriptor and a JSON string. It replies with the accepted status and JSON, or the refused status alone. Call 1 (`policy`) takes `{}` and returns `EgressPolicyReply`. Call 2 (`ask`) takes `host`, `port`, optional `command` and optional `call`, and returns `EgressAskReply`. Call 3 (`report`) takes `EgressReportPayload` for the leased assignment and returns `{}`. The broker supplies command context from its own active run.

The runtime reserves transactions 100 to 199 on `app.receptor.ISandbox`, separate from slot calls 1 to 11. [The runtime calls](../protocol/modules.json) list the ones it answers. It refuses every other code.

Use the descriptors, codes, JSON payloads, file descriptors, egress callback, accepted and refused replies in [the sandbox contract](../protocol/sandboxes.json) and the linked [core sandbox types](../apps/android/core/src/main/kotlin/receptor/core/sandbox). For these calls the existing sandbox reply shape applies. For example, a refused reply contains only the status integer after the exception header. A slot serves the interface from `app.receptor.sandbox.SandboxModuleService`, which `app.receptor.permission.BIND_MODULE` guards, and admits only the base app by uid and its full current signer set before it reads a Parcel. A request is at most 384 KiB, and a run frame is at most 512 KiB.

| Call | Arguments, reply and failure |
| --- | --- |
| `run` | Use the sandbox run stream and run frames. Send `cmd` and `timeoutMs` of 1 to 3,600,000, plus optional `cwd`, `background`, `trigger` and `usesEgressProxy`. `trigger` holds `name` and `event`. Cap the event at 100,000 UTF-16 code units. Refuse a request with a `call` field: a run carries no grant. After the existing stream descriptor append one non-null strong Binder for `attach`. Refuse if the slot cannot start or the Binder is absent. The transaction acknowledges starting. The stream reports ticks, jobs, results and timeout. |
| `view` | Take the existing view input (`path` and optional `lines`, `max_px` and `crop`) and output FD. Return the existing `ViewOutcome`. An unreadable or out-of-scope path is a view outcome. |
| `read_file` | Take an absolute `path`. Return a read-only FD to a regular file in the slot's allowed roots. Refuse if it cannot be opened safely. |
| `stop_all` | Take `{}`. Stop the slot's runs and egress. Refuse if the slot cannot stop them. |
| `wipe` | Take `{}`. Stop the slot and clear its files. Refuse if the wipe fails. Allow 60,000 ms. |
| `usage` | Take `{}`. Return `totalBytes`, `runningJobs` and `fileCount` as non-negative integers. Refuse if measurement fails. |
| `write_file` | Take an absolute `path`. Create a regular file in an allowed root and return a write FD. Use the existing file collision status when it already exists. |
| `discard_file` | Take `path` and the FD to the file being discarded. Remove the path only if it still names the same file. Refuse on a mismatch. |
| `export_home` | Take `{}`. Return a read FD for the existing [home archive](../apps/android/shell/src/main/kotlin/receptor/shell/HomeArchive.kt). Refuse if export cannot start. |
| `import_home` | Take `{}` and an archive read FD. Return accepted after a successful import, or refused on a bad archive or failed import. The transaction may wait for the transfer deadline. |
| `egress_attach` | Take `{}` and the egress callback Binder, or null to detach. Accept if attached or detached successfully. The slot passes the connection FD to the host through the existing egress callback. |

Use the normal Binder deadline unless the table specifies a longer one. Use a 393,216-byte request cap for this interface. The run and attached command streams use UTF-8 JSON lines of at most 524,288 bytes each. A run follows its requested execution limit. Bound a view stream to 8,388,608 bytes, with at most 16,384 bytes of text output. File and home transfers have a 30,000 ms idle limit and a 3,600,000 ms overall deadline. Use the slot's existing storage limit as the maximum file transfer payload and bound an archive's expanded data by the destination slot's limit. Close streams on failure, revocation or overrun. A refused Binder call maps to `failed`; a dead binding maps to `unavailable`.

The `attach` Binder uses descriptor `app.receptor.IAttach`. It is scoped to one run and the authenticated uid of its approved slot. Code 4, `open_command`, takes the token and one bidirectional command stream via `writeFileDescriptor`. Reply with `writeNoException()` and integer `1` for accepted or `0` for refused. The usual 5,000 ms Binder deadline applies to attachment. The stream starts with the existing [command hello and frames](../apps/android/core/src/main/kotlin/receptor/core/wire/Wire.kt). The hello contains `v: 1`, `op: "cmd"`, `argv` and optional `cwd`, and never says who is calling: refuse one with a `grant`, `home`, `call` or `check_local` field. Bind authority to the run when creating the Binder. Read no identity or grant from the hello. The base app uses the existing command path, timeouts and frames for the attached command, within the remaining run lifetime, pausing execution-time accounting while an owner request for that run is open. Local preflights (`--version` and `LocalCommand`) are recognised from `argv` via the command registry. Check the slot uid, current pin, assignment and run lifetime on each attachment. On run end, revocation or connection loss, refuse new streams and close those still open. Each Code run gets its own local Unix socket in `RECEPTOR_SOCKET`; the slot treats the socket name as routing data only, verifies kernel peer uid and session/start-time membership against that run's `setsid` leader before calling `open_command`, and cancels foreground and background work on host death or run-stream loss.

### Callbacks

Screen, Texts and Places callback descriptor `app.receptor.IModuleCallback` uses one-way transactions. Write the token and one JSON string. There is no reply. Code 1, `front_changed`, carries `package` (null when no app is in front). Code 2, `text_received`, carries the Texts watch fields. Code 3, `acting_stopped`, carries `{}`. Code 4, `places_update`, carries the Places watch fields. Send only the event for that registration. A new registration replaces the previous one of the same kind. The base app checks the calling uid and signing pin against the registered service, checks the registration is still live and parses the event before dispatching it. Use the egress callback and run-scoped `attach` as specified by `code/1`.

Cap each Screen, Texts or Places callback at 16,384 JSON bytes and ten events per second per registration. Drop oversized events and events over the rate cap. Retain the latest front app state for the next permitted send. A stop event uses its own registration. Use the Android Binder death notification and stop sending when the host dies. The base app can drop a registration immediately, including events already in transit. Stop watching when the base app unregisters or unbinds.

### `commands/1`

Planned, not yet served. The reserved name and descriptor are `commands/1` and `app.receptor.ICommandsModule`. A future version can describe an ability and its new commands for approval, including each command's tier and whether it is irreversible. Agents would use `receptor mod <name> <command>`. There is no command declaration schema or Binder operation for it in this contract.

## Versioning

Use a new major for a breaking change to an interface. The base app serves the newest two supported majors of an interface for at least one release after adding a major. Negotiate through the declared interface keys at discovery. Minor additions are optional JSON fields. Older readers ignore them. A missing optional field keeps the original behaviour. An interface key alone never grants access. Existing keys, descriptors, transaction numbers and meanings remain stable within a major.

## Threat model

A module is an Android app with its own permissions. Android may let it read, act or send data off the phone on its own. Receptor's audit covers requests made through the base app. The owner reviews Android permissions alongside the declared scope before approval. The base app limits what it delegates, keeps its fingerprint and settings under owner control and shares the saved PIN only under the Unlock PIN switch. The module cannot supply the fingerprint. Approval screens filter obscured touches.

| Threat | Base app or module response |
| --- | --- |
| A replacement APK or a module update widens access. | Verify the current signer set, pin the approved scope, show module version changes in Activity and require approval for widening. |
| Another app drives the module or claims the signature permission. | Match the base app's package, unique uid ownership and current signing certificate in every transaction. |
| Module output injects instructions or floods the host. | Taint and redact text. Validate and cap replies and events. Apply deadlines, discard late data and release bindings on death. Repeated failures can turn the module off and alert the owner. |
| A module seeks unrelated agent data or calls the broker. | Pass only call arguments and scoped callbacks. The broker authenticates its peers. It exposes no general module entry point. |
| A module misstates what it did. | Apply standard call tiers and the base app's gates. Treat module reports as untrusted. Activity records what the base app requested. |
| A Screen module misstates window facts. | The base app relies on window facts from the pinned, approved module. It validates those facts and retains every policy decision. |

## Public names

| Kind | Names |
| --- | --- |
| APKs and components | `app.receptor.module.screen`, `app.receptor.module.screen.ScreenModuleService`, `app.receptor.module.screen.ScreenService`, `app.receptor.module.sms`, `app.receptor.module.sms.TextsModuleService`, `app.receptor.module.sms.SmsReceiver`, `app.receptor.module.places`, `app.receptor.module.places.PlacesModuleService`, `app.receptor.module.places.PlacesReceiver`, `app.receptor.module.places.PlacesSettingsActivity`, `app.receptor.module.code`, `app.receptor.runtime.CodeModuleService`, `app.receptor.sandbox.SandboxModuleService`. Code reuses the existing runtime and slot package names. |
| Discovery | `app.receptor.action.MODULE`, `app.receptor.permission.BIND_MODULE`, `receptor.module` |
| Declaration | `version`, `id`, `interfaces`, `requires`, `abilities`, `slot`. Ability fields `id`, `title`, `description`, `interface`, `tier`. Tiers `read`, `act`, `outbound`. |
| Interfaces and descriptors | `screen/1` uses `app.receptor.IScreenModule`. `screen.pin/1` uses `app.receptor.IPinModule`. `texts/1` uses `app.receptor.ITextsModule`. `places/1` uses `app.receptor.IPlacesModule`. `code/1` uses the existing `app.receptor.ISandbox` and `app.receptor.IAttach` descriptors. `commands/1` and `app.receptor.ICommandsModule` are reserved. |
| Screen calls | `snapshot`, `press`, `gesture`, `type`, `key`, `wait_for`, `find`, `screenshot`, `front_app`, `show_acting`, `watch` |
| Screen fields | `package`, `snapshotId`, `nodes`, `node`, `id`, `parent`, `bounds`, `flags`, `x`, `y`, `left`, `top`, `right`, `bottom`, `target`, `kind`, `points`, `durationMs`, `text`, `append`, `key`, `selector`, `contains`, `desc`, `res`, `role`, `class`, `hint`, `labelFor`, `nth`, `timeoutMs`, `gone`, `match`, `width`, `height`, `active`, `pin`, `windows`, `type`, `locales`, `texts`, `fields`, `field` |
| Screen values | Press kinds `tap`, `long`, `scroll_forward`, `scroll_backward`. Node flags `clickable`, `long_clickable`, `scrollable`, `editable`, `password`, `visible`, `focused`, `enabled`, `checkable`, `checked`, `selected`. Window types `application`, `input_method`, `system`, `accessibility_overlay`, `split_divider`. Keys `back`, `home`, `recents`, `notifications`, `quick-settings`, `lock`. |
| Texts calls and fields | `send`, `query`, `watch`. Fields `to`, `body`, `uri`, `projection`, `selection`, `selectionArgs`, `limit`, `sortOrder`, `rows`. |
| Callbacks and Code addition | `app.receptor.IModuleCallback`. Events `front_changed`, `text_received`, `acting_stopped`. Event fields `package`, `from`, `body`, `receivedMs`. Code run Binder argument `attach` and transaction `open_command`. |
| Refusals | Reply field `reason`. New names `moved`, `invalid`, `timeout`. Shared names `not-found`, `ambiguous`, `failed`, `busy`, `unavailable`. |
| Audit actions | `module.on`, `module.off`, `module.blocked` |
| Turn-off reasons | `removed`, `reinstalled`, `not-offered`, `more-android-access`, `missing-requirement` |
| Reserved command | `receptor mod <name> <command>` |
| Contract shape names | `Point`, `Bounds`, `NodeRef`, `Node`, `NodeFlag`, `Snapshot`, `Match`, `Selector`, `PressKind`, `ScreenKey`, `Window`, `WindowType`, `Field`. Code refers to the existing `SandboxTrigger` and `ViewOutcome` types. |
| Parser failure names | `declaration`, `invalid`, `missing`, `limit`, `duplicate`, `unsupported` |
| Files | `docs/module-spec.md`, `protocol/modules.json` |

### Agent guides

A provider may declare up to four `guides`, one per served interface. Approval covers each topic and interface. The SHA-256 digest and byte size verify the file at read time. Changing those two values alone does not require approval. When the installed declaration matches a stored hash that covers guide content too, the broker stores the scope hash on scan. Sandbox declarations cannot carry guides.

Only our own Screen, PIN Unlock, Texts, Places and Code packages, signed like the base, supply guides. Read at most 8 KiB of UTF-8 Markdown from `assets/skills/receptor-<topic>/SKILL.md`. Check the selected provider before and after reading, and match the declared bytes before returning the file. A topic grants no access.
