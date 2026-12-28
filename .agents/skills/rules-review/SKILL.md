---
name: rules-review
description: Review a Receptor diff against AGENTS.md and report findings by severity. Use on a branch or PR before it leaves draft, or when asked to review against the house rules. Reviews only; never edits.
---

# Rules review

Review **the diff**, never the whole repository: `git diff origin/main...HEAD` (or the PR's base). Read every changed file in full around each hunk, so a finding is about the code as it will stand.

## Severity

- **Blocking.** Breaks the build or a convention test; opens a trust, privacy or data-loss hole; adds a second door; moves a public-API name without a migration or keep rule and the maintainer's approval; changes behaviour inside a refactor; leaves debt that is costly to undo (a persisted shape, a public command name).
- **Strong.** Structural taste that compounds: a vague or dishonest name, a magic value, a scattered `when (kind)`, a file past 300 lines, a rule outside `core` that could live there. Fixed before merge unless the author says why not.
- **Nit.** Wording, ordering, a slightly better name. Never gates.

Updates keep the owner's data (`AGENTS.md` rule 8). A change to a table or to stored JSON without an upgrade step and a fixture is blocking, and so is a step that wipes data or touches audit rows.

## What to check, and where the reason lives

| Area | Look for | Reference |
| --- | --- | --- |
| Naming | Verb table, predicates, units, names that hide a write or an audit entry | `references/naming.md` |
| Values | Literal `db` keys, audit actions, routes, durations; nullable-as-state | `references/values-and-state.md` |
| Doors and layers | A second copy of a door; `android.*` in `core`; a rule in a composable | `references/doors-and-layers.md` |
| Layout | A new file in an app's root package that isn't a manifest component or wiring; a package by kind or past 25 files; a command away from its feature | `references/layout.md` |
| Trust | Input not parsed at the boundary; identity from caller input; agent reaching an owner setting | `references/trust.md` |
| Failures and data | Silent `runCatching`; personal data in a log; backward-compatibility code for stored data | `references/failures-and-data.md` |
| Comments | Any comment the diff adds | `references/comments.md` and the `comment-purge` skill |
| Tests | Bug fix without a failing test; refactor without characterisation; convention test without a found-count | `references/tests.md` |
| UI | Colours, sizes or spacing not from `ReceptorTheme`/`Dimens`; state that doesn't redraw | `references/ui.md` |

## Report

```
## Blocking
- broker/.../AppPinUse.kt:61 — Naming (`type` also admits through AppGate, which may ask the owner) — rename to `admitAndType` or split the admit out — a name that hides a request to the owner surprises the caller.

## Strong
- ...

## Nit
- ...

## Done well
- `Risks.Switch` carries each switch's level, so the level is declared once.
```

Each finding: location, rule, fix, one clause of why. Then a short "Done well" list. Say "none" for an empty tier. Don't edit files.
