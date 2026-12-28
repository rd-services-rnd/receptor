# Values and state

**Why:** a literal typed at two use sites drifts. A key typed as `"risk_${s.id}"` in one file and read back in another is a rename waiting to lose data.

- Database keys, audit action names, notification ids, routes and durations come from one typed definition: an enum, a sealed type or a constants object next to the door that owns them.
- `Notices.MAX` is the pattern: one name, used everywhere.
- State is a type, not a sentinel. A stored `"1"` or `"0"` is acceptable only behind a parser that turns it into a typed value, as `StoredSwitch.parse` does.
- A nullable that "means" something (null label = Health Connect) is a missing type.
- When behaviour varies by kind, the enum carries it. `Risks.Switch.level` is right; a `when (switch)` in the UI choosing a level would be wrong.
