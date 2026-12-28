---
name: comment-purge
description: Judge and remove comments in Receptor's code (Kotlin, Go, TypeScript, shell). Diff mode covers what a branch added; sweep mode clears one module per PR. Use before a PR leaves draft, or to sweep a module down to the comment budget.
---

# Comment purge

Code explains itself. Delete is the default verdict. Rules: `AGENTS.md`, "Comments". Verdicts and the refactor table: `references/verdicts.md`.

## Modes

- **Diff** (default): every comment the branch added or changed. `git diff origin/main...HEAD -U0 -- '*.kt' '*.kts' '*.go' '*.ts' '*.sh' '*.yml' '*.xml' '*.pro'` and judge each added comment line.
- **Sweep `<module>`**: every comment in one module (`core`, `server`, `broker`, `runtime`, `conventions`, `build-scripts`, `cli`, `relay`, `shell-scripts`). One module per PR, never mixed with feature work. A large module may split by package, one commit each.
- **`--report-only`**: list verdicts and counts, edit nothing.

## Steps

1. List the comments. `apps/android/gradlew -p conventions test` from the repository root prints the per-module table; for a file list, read the sources.
2. Give each comment a verdict from `references/verdicts.md`. DELETE is the default. If a comment may guard a constraint (an ordering, a thread, an Android quirk), read the code it covers before choosing, and treat it as REFACTOR unless the code shows the constraint is gone.
3. For REFACTOR, make the change the table names: a rename, an extracted function, a constant or type, or a test. A test that replaces a comment must fail when its constraint is broken: break it once, watch it fail, restore.
4. KEEP only when no name, type, function or test can carry it. One line. List each survivor in the PR with why.
5. Never change behaviour. A sweep is a pure refactor.
6. Verify: build the module from `apps/android` (`./gradlew :<module>:test`, or `:broker:testDebugUnitTest`), then run `apps/android/gradlew -p conventions test` from the repository root. Every module must be within budget with nothing banned; there is no allowlist.
7. Report:

```
Module broker: 903 → 4 comment lines (6.75% → 0.03%), banned 70 → 0.
Deleted 612 · Refactored 287 (names 190, functions 61, constants 22, tests 14) · Kept 4.
Kept:
- Selectors.kt:88 "Android reports bounds in window space here" — no name can carry which space.
Tests: :broker:testDebugUnitTest 41 passed; conventions passed.
```

## Watch for

- A comment that guards a real constraint (an ordering, a thread, an Android quirk). Deleting it alone loses the guard: turn it into a test or a name. In a sweep, ask this for every deletion.
- A banner splitting a file into sections: the file needs splitting, which is its own PR; delete the banner here and note the follow-up.
- KDoc on a public-looking function: still a comment here. Receptor has no published API.
