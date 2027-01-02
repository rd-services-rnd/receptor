# Data upgrades

An update keeps the owner's data. Connections, tokens, the audit log, settings, triggers, links, events, places and undo records all survive it. Nothing in Receptor wipes the broker database on an update.

## How the broker database upgrades

- `BrokerSchema.STATEMENTS` is the current schema. `BrokerSchemaHashes` (broker tests) pins a hash of it for each version.
- `BrokerSchema.OLDEST_UPGRADABLE_VERSION` is 23, the oldest version this code can open.
- `broker/upgrade/BrokerUpgrade` lists one step per version after that, from N to N+1, in order.
- `BrokerSchema.VERSION` is the `toVersion` of the last step, so the version only rises when a step is added.
- `Db.onUpgrade` runs the steps from the stored version to the current one, in the transaction Android opens for it. A step that throws rolls the whole upgrade back.
- `BrokerUpgradePlan` refuses three cases and never wipes: a database older than `BrokerSchema.OLDEST_UPGRADABLE_VERSION`, a database from a newer build, and a missing step. A refusal logs one line and throws, so the broker fails to start and the data stays on the phone.
- A downgrade is refused the same way. Android doesn't install an older build over a newer one without an uninstall, which clears the data anyway.

## When a sign-in was collected

`collectedAt` on a stored connection is when its AI app first had its sign-in. The step to version 25 fills it from `lastUsedAt` for a connection used since its last sign-in. Any other connection stays without one until the relay reports it.

`uncollectedIds` on a shared item lists the agents it was approved for before they had their sign-in. Activity says the item was shared once the agent has it. A row without the list has none.

## Where set-up was left

`setup_place` holds what the owner has chosen so far in set-up: the question, the AI app, whether that app is on a computer, and any way of connecting without an account. `SetupPage.decide` works out the page from it, so no page is stored. `start` says what opened set-up: the first launch, Home, another AI app or a reconnect. `isPutOff` means the owner is doing something else and set-up waits for them. `waitingQuestion` is the first question, kept with the connection it was picked for until that agent has used the phone. When there is no value, nothing has been chosen.

The step to version 26 writes it from `first_question`, `gateway_sign_in_return` and `connecting_on_computer`, then removes those three. `setup_done` stays. It only says whether the server may start.

## Wide access

The optional scalar `wide_access_<connection id>` holds when an agent got access that never asks, and when its next reminder is due. When there is no value, the first check writes one with no start date, two weeks from its first reminder.

## Risky abilities for each agent

Each stored agent lists its risky abilities by key in `riskyAbilities`. A row without the list has none. A key this build doesn't know makes the row invalid, as an unknown `asking` key does.

Version 27 removes `camera` from that list and removes the old phone-wide risky Camera switch. An agent keeps its Camera grant only if both phone switches and its own grant were on and it could act.

## Adding a step

1. Write the step as a named function in its own file in `broker/upgrade`. It takes the `SQLiteDatabase` Android passes in, reads and writes through `findStored` and `saveStored` for kv rows, and works on the stored shape as it was at that version. It never rewrites, deletes or reorders audit rows.
2. Add an entry to `BrokerUpgrade` with the version it upgrades from and the function.
3. If the tables changed, update `BrokerSchema.STATEMENTS` and pin the new hash under the new version in `BrokerSchemaHashes`. If only stored JSON changed, pin the same hash and add the version to `versionsThatChangedOnlyStoredValues` in `BrokerSchemaTest`.
4. Add `broker/src/test/resources/schema-fixtures/broker-<new version>.json`, built from the new version's own CREATE statements with representative rows in every table and a valid audit chain. Keep every older fixture.
5. In `DbUpgradeChecks` (instrumented), add the kv keys the step rewrites to `REWRITTEN_KEYS` and check what it wrote. The check fails for a step that isn't listed.
6. In `apps/android`, run `./gradlew :broker:testDebugUnitTest`. `device-checks.yml` runs `DbUpgradeInstrumentation` on an emulator in the PR. To run it yourself:

   ```
   ./gradlew :broker:assembleDebug :broker:assembleDebugAndroidTest
   adb install -r broker/build/outputs/apk/debug/broker-debug.apk
   adb install -r broker/build/outputs/apk/androidTest/debug/broker-debug-androidTest.apk
   adb shell am instrument -w app.receptor.broker.test/app.receptor.broker.DbUpgradeInstrumentation
   ```

`SchemaFixturesTest` fails when a version has no fixture, when a fixture's schema doesn't match the hash pinned for its version, or when the newest fixture isn't the current schema. `BrokerUpgradeTest` fails when the steps skip or repeat a version.

## Changing a stored shape

Stored JSON is read through `ReceptorJson`, which ignores keys it doesn't know and reads a missing nullable field as null.

- A new field in a stored class gets a default. `StoredShapesTest` (core) and `BrokerStoredShapesTest` pin each stored class's required fields and fail when one is added.
- A renamed or removed field, a changed meaning or a changed enum value needs an upgrade step that rewrites the rows.
- When an older build can still read the data, change it in two releases: first write the new shape and keep reading the old one, then clean up.

## Apps on different builds

Receptor, Receptor Code, the sandboxes and the modules are separate apps, so a phone can hold different builds of them. The interfaces they share are versioned: see "Versioning" in the [module contract](module-spec.md). A new call or a new required field ships on the reader's side first, and the writer starts using it in the next release.
