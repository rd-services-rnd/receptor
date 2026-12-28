# Tests

**Why:** tests are the contract a rewrite keeps. Thin tests let a refactor change behaviour unseen.

- A bug fix starts with a test that fails on the bug.
- A refactor of code with thin tests starts with characterisation tests that pin today's output.
- A notable feature gets a test through its real entry point: a `Command` run through `Commands`, the server through `EndToEndTest`.
- A test asserts what crossed the boundary (the JSON a command emitted, the frame sent), not an internal value.
- A convention test that walks files asserts how many it found (`requireFound`).
- Test names state behaviour in plain words.
- UI, lifecycle and accessibility fixes say whether they were checked on a device or emulator; if not, they are labelled unverified.
