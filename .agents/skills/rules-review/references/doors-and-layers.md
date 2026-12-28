# Doors and layers

**Why:** two implementations of one job disagree eventually, and a fix lands in only one. Layers keep the rules testable on the JVM.

- The door table is in `AGENTS.md`. Adding a second copy (another app-label helper, another way to read a setting, a direct `db.find` for something `Prefs` owns) is Blocking.
- Removing a known second door is welcome; the module's `AGENTS.md` lists them.
- `core` has no `android.*` and no Ktor (`LayeringConventionTest`). A decision over plain values (is this app financial, which level wins, is this text a code) belongs in `core`.
- A composable reads state and calls a door. It doesn't decide policy: `HiddenAppsScreen` choosing what "hidden" means would be wrong; `DenyList` decides.
- `broker` and `runtime` talk only through `core/sandbox` and `core/wire`.
- A new mechanism (cache, queue, retry loop) needs the maintainer's say-so first. Prefer a platform feature or an existing helper.
