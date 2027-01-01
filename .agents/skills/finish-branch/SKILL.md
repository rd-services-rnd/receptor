---
name: finish-branch
description: The passes a Receptor branch runs before its PR leaves draft — rules review, copy review, correctness review, reuse pass, dead-code sweep, comment purge — each limited to what the branch added. Use when a branch is feature-complete.
---

# Finish a branch

Every pass looks only at what the branch added: `git diff origin/main...HEAD`. After a pass that changed code, the module's tests and `apps/android/gradlew -p conventions test` (from the repository root) must pass before the next one starts. The two clean-up passes come last because the earlier ones change code.

1. **Rules review** (`rules-review`, or the `rules-reviewer` agent). Fix Blocking and Strong findings, or write down why not. Leave added comments to the purge.
2. **Copy review** (`app-copy`), when the branch adds or changes owner-facing text. It checks every line on each changed screen, including old, folded and "legal" ones. Fix every Reject and Rewrite, and see each changed string on a screen, before and after, with every fold open.
3. **Correctness review.** Read the diff for bugs: wrong conditions, missing guards, threading (main thread vs `Dispatchers.IO`), lifecycle, an absorbed failure. Use `/code-review` when available.
4. **Reuse and simplification.** A generic helper the branch added (labels, time formatting, JSON) moves to its shared home or is replaced by the existing one. Simplify what grew. Use `/simplify` when available.
5. **Dead-code sweep.** Every new symbol, file, string, resource, allowlist entry and test has a user other than its own test. Search for each new name. Delete what has none. Check no live code still names a symbol the branch deleted or renamed.
6. **Comment purge**, diff mode (`comment-purge`).

## Report

```
finish-branch: 6 passes.
Rules review: 1 Blocking fixed (second app-label helper), 2 Strong fixed, 1 Nit left.
Copy: 4 strings, 1 Reject fixed (banner restated its title), 3 Keep; seen on emulator-5554.
Correctness: 1 fix (sheet state not reset on dismiss).
Reuse: `appLabel` replaced by `AppLabels.find`.
Dead code: removed 3 (unused `hiddenInstalled` overload, 2 strings).
Comments: 5 added → 0 (4 deleted, 1 renamed into `swipeUpToPinPad`).
Ran: :core:test, :server:test, conventions (passed); :broker:testDebugUnitTest (CI).
Follow-ups: split Connections.kt along its seams (near the 400-line limit).
```

Name what ran and what didn't. A pass that couldn't run (no Android SDK, no device) is listed as not run.
