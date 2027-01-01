# UI

**Why:** the owner judges Receptor by its screens. Literals drift from the theme, and state that doesn't redraw looks broken.

- Colours, type, sizes and spacing come from `ReceptorTheme` and `Dimens`.
- Shared parts (`ListRow`, `RichRow`, `Sheet`, `FilledButton`, `Banner`) before new ones.
- State that changes after a fingerprint must redraw at once: bump a local `version` or read from state the change updates.
- A screen reads from a door and calls a door. Policy (what "hidden" or "risky" means) is decided outside the composable.
- British spelling, short sentences, no placeholder data shown as real. Judge owner-facing wording with the `app-copy` skill, old and folded lines included.
