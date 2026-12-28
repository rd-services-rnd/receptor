# sandbox

Receptor Sandbox: one app per slot in `core/sandbox/SandboxSlot`, built as one flavour per slot from `protocol/sandboxes.json`. Each flavour's package is its slot's; the offline flavours remove `android.permission.INTERNET` (`src/offline/AndroidManifest.xml`). No launcher, no UI, no dangerous permission.

A sandbox runs one agent's processes. `SandboxModuleService` is its only way in. It is guarded by `app.receptor.permission.BIND_MODULE`, answers only the explicit module action, and admits only the base app by uid and its full current signer set (`BrokerCaller`, shared with the modules through `modules/shared`). The sandbox declares `BIND_MODULE` to guard the service and never requests it, because agent code runs as the sandbox app. Anything else is refused and logged, before any Parcel is read, and every descriptor read from a refused call is closed (`SandboxDispatch`, behind `SandboxStub`). `core/sandbox/SandboxCallRules` caps a request at 384 KiB, a run frame at 512 KiB and a view's bytes, and expects the run's `IAttach` binder after the descriptor; a run without a live one is refused. `SandboxModuleService` advertises `app.receptor.action.MODULE` and `receptor.module` (`@raw/module`), generated per flavour from `protocol/sandboxes.json` with id `app.receptor.module.code`, `interfaces: ["code/1"]`, its `slot` and `abilities: []`, so the base app discovers and reviews the sandboxes alongside the runtime. The calls (`core/sandbox/SandboxCall`) are answered by `SandboxCalls`: `run` through `shell/SandboxRunner`, `view` through `shell/FileView`, `read_file`, `write_file`, `stop_all`, `wipe` and `usage` through `shell/SandboxFiles`, `export_home` and `import_home` through `shell/HomeArchive`.

Each run starts its own `CodeRunBridge` with a per-run abstract local socket, named in `RECEPTOR_SOCKET`. It checks the kernel peer uid and `RunAttribution` membership against that run's `setsid` leader before it forwards a descriptor to the run's `attach` binder via `open_command` (code 4, 5,000 ms deadline). When the host dies it cancels foreground and background work.

Staying alive: the sandbox has no foreground service. Its process, and the jobs it started, live only while something holds a binding. The base app keeps it bound while any of its jobs runs (`androidkit/SandboxClient`). Stop cancels pending launches, kills the other processes of the uid, and checks again after draining launches. File links use descriptors and uploads create a new file under home.

Logging goes through `SandboxLog`: stable events only.

The service owns one egress bridge (`EgressBridge`) and closes it when it stops.

Tests: `./gradlew :sandbox:testOffline1DebugUnitTest` checks the flavours against `SandboxSlot`, the generated declaration (`SandboxDeclarationTest`), the transaction path (caller admission, binder and request rules, descriptor closure), the per-run bridge and the egress listener. Parcels and the calls themselves are checked on a device.
