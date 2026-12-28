# Failures and persisted data

**Why:** a swallowed failure is a bug report nobody can file.

- A `catch` or `runCatching { }.getOrNull()` that doesn't rethrow logs one event: a stable message plus ids and counts. Never message bodies, phone numbers, names, PINs or tokens.
- A deliberate drop is named for it (`readOrUsePackageName`), so the reader sees the fallback without a comment.
- Pick the level by whose fault it was: the owner's or Android's state (permission off, app missing) is info; a bug in Receptor is a warning or error.
- A stored shape change comes with an upgrade step in `broker/upgrade/BrokerUpgrade` and a fixture for the new version (`AGENTS.md` rule 8, `docs/data-upgrades.md`). A new field in a stored class has a default. When an older build can still read the data, the change takes two releases. A corrupt row still needs a logged, safe fallback.
