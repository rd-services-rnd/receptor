# Naming

**Why:** a reader trusts a name instead of opening the function. A name that hides work makes every caller wrong in a way review can't see.

- A function does what its name says and nothing more. `Risks.isOn` also counts Full access, so it means "in force"; `Risks.isSwitchedOn` is the raw switch. When two meanings exist, both get names.
- Verbs follow the table in `AGENTS.md`. `find` returns null; `get` throws. A `get` that writes a default back is a `getOrCreate`.
- Name the operation, not the caller's goal: `DenyList.listHiddenPackages()` says which packages, where `packages()` did not.
- Booleans are predicates (`isLocked`, `hasPin`). Quantities carry units (`ASK_WAIT_MS`, `radiusM`).
- Don't name the type or technology: `pinStore`, `appList`.
- A rename that breaks the standard goes in its own PR. Inside a feature, flag it as Strong and suggest the follow-up.
