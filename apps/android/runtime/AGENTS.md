# runtime

Receptor Code serves `code/1` through `CodeModuleService`. It makes no approval decisions, starts no process and hosts no connection. [BrokerConnectionHost](../broker/src/main/kotlin/app/receptor/broker/connection/BrokerConnectionHost.kt) in the base app does the hosting, and each [sandbox](../sandbox/AGENTS.md) runs its own agent's processes.

- `CodeModuleService` and `CodeModuleDispatch` check that the caller is the base app before they read a request, then open or close an egress lease (`core/sandbox/CodeRuntimeCall`). Every other call is refused and logged.
- `RuntimeEgressLeases` holds one lease for each offline sandbox whose agent may reach allowed sites. It passes the traffic through the proxy in `server/egress`, which asks the base app about each site. A lease ends when the base app closes it, unbinds or dies.
- `EgressCallbackBinder` takes connections only from the sandbox named in the lease.
- `CodeSettingsActivity` opens App info. `PermissionActivity` asks Android for this app's own file permissions when the base app starts it.

Logging goes through `RuntimeLog`, including the server callbacks. It records stable events, never exception details.

## Tests

Run `./gradlew :runtime:testDebugUnitTest` from `apps/android`. Start with `CodeModuleServiceTest` and `CodeDeclarationTest`. `PermissionInstrumentation` checks the permission screen on a device.
