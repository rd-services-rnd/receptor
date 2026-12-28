# Trust and boundaries

**Why:** Receptor gives an agent a phone. Every hole is reachable by text the agent read from someone else.

- Parse at the boundary: MCP arguments, `receptor` arguments (`Call.args`), socket frames, intents and extras, files, screen and notification text. After parsing, code takes the typed value.
- Identity comes from the token and the socket's peer credentials (`Call.caller`), never from an argument.
- An agent can never reach an owner setting. A new command that writes to `Prefs`, `Risks`, `DenyList`, approvals or the audit switch is Blocking.
- Anything outbound or irreversible is audited and goes through `Approvals` when the owner's setting says to ask.
- Text from other people stays data: `untrusted(...)` marks a session that read it.
- Secrets (PINs, tokens) are sealed with the keystore, never logged, never returned to the agent.
