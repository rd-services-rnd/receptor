# Verdicts

## DELETE

- Points outside the code: people, dates, PRs or issues, spec ids like `(D10)` or `(7.5)`, reviews, requests, personal machines.
- History: "previously", "no longer", "used to", "for now".
- Narrates the next lines: `// Read the label` above `val label = ...`.
- Restates a name or type: `/** The app, once started; null in tests. */` above `var app: BrokerApp?` (the nullable type already says it).
- Section banners: `// ---- Doing it ----`.
- Arguments for the change, descriptions of another file, sample values.
- Commented-out code and `TODO`.

## REFACTOR

| The comment says | Put it in |
| --- | --- |
| A unit or format: `// ms` | The name: `waitMs`, `ASK_WAIT_MS` |
| What a block does: `// Swipe up to the PIN pad` | An extracted function: `swipeUpToPinPad()` |
| Why a value: `// 60 seconds` | A named constant: `WAIT_MS` |
| A rule over values: `// -1 means on` | A type or constant: `StoredSwitch.ON`, or a sealed type |
| What a function returns: `/** When s switches itself off, or null if kept */` | A precise name or return type: `findSwitchOffTime` |
| An ordering or invariant: `// must run after the dump` | A test that fails when the order breaks |
| An Android quirk: `// Pixels swallow a swipe that starts on the sensor` | A named guard with a test: `swipePathsAvoidingFingerprintSensor()` |
| Who may call it: `// Owner only: call after their fingerprint` | The type: take a `FingerprintConfirmed` token, or move it behind the UI door |
| Why something is skipped: `// treat as end of output` | A function named for it: `readUntilClosed()` |

## KEEP

Only when every row above is impossible. One line, stating a fact about the outside world that no code can show (an Android behaviour with no observable test hook). The PR lists it with why. Expect none in most files.
