# shellkit

An Android library for the sandboxes (`sandbox`). It carries the bundled native tools and the `receptor` CLI as `jniLibs` (`buildCli` builds the CLI; `native/out` holds the rest), and the licence texts of those programs in `assets/licenses`.

- `UidProcesses.killAllButThisOne`: `kill(-1)`, every process of the uid but the caller.
- `NonBlockingRegularFiles`: opens a regular file without waiting on a pipe or a device.
- `ShellLog`: the stable-event log the app supplies (`SandboxLog`).

Rules here: no decision the broker should make, no UI. Every class takes its log from the app.
