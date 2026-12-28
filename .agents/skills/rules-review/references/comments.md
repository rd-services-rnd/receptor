# Comments

**Why:** a comment is a second copy of the code's meaning that nothing checks. It goes stale silently, and comments that point outside the code (people, dates, tickets, spec sections) mean nothing to the next reader.

- Every comment the diff adds is a finding unless it is a tool directive or a one-line survivor the PR justifies.
- Use the `comment-purge` skill's verdicts: DELETE, REFACTOR (into a name, type, function or test) or KEEP.
- A banned comment (`BannedComment`) is Blocking: the build fails on it.
