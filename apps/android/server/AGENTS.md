# server

| Package | Responsibility |
| --- | --- |
| `mcp` | Admit, run and audit tool calls, including sandbox execution. |
| `http` | Serve local HTTP requests, OAuth, MCP and dashboard routes. |
| `files` | Serve file links, receive uploads and read files for `view`. |
| `hosted` | Enrol the phone, maintain the relay connection and answer gateway requests. |
| `direct` | Check direct addresses, discover Tailscale and serve the public listener. |
| `egress` | Check outbound connections against broker policy and proxy allowed traffic. |
| `broker` | Call the broker and run the triggers it supplies. |
| `update` | Read the newest entry of the update feed. |

The Ktor side of hosting, run by `broker/connection/BrokerConnectionHost`. Receptor Code uses only `egress`. It holds `/mcp`, the OAuth endpoints, file links (`Files` adapts the Ktor routes; `FileAnswers` answers them for the HTTP server and for `GatewayLink`, over `FileExchange`), the shell tool (`Tools`, `FileViewer`, over `Shell` from the `shell` module) and the hosted address: `HostedLink` holds the socket to the relay, sends the app version and device name on it (`PhoneSocketHeaders`), keeps the relay's last word on whether an account owns the phone (the `owner` frame, reported as `not-linked` by `toHeartbeatState`), and enrols with the owner's sign-in grant only, and the `GatewayLink` it is given answers gateway requests that arrive on it, holding a request that names a body of bytes until its binary frame arrives, and answering 503 (`GatewayRefusal`) a request it must drop while it waits (`GatewayFrame` is what it sends back, text or binary). `UpdateFeedClient` asks the relay for the newest feed entry with the enrolment `HostedLink` holds (`findEnrolment`, `bearer`) and its client. Both listeners bind only to loopback and the Tailscale address. The private listener uses `HostAllowList`. The optional `PublicListener` serves one HTTPS origin behind the owner’s front. Both ignore forwarding headers.

Rules here: no Android imports. Every request body is parsed into a typed value at the route before anything uses it. Who is calling comes from the verified token, never the request body.

Tests: `./gradlew :server:test` from `apps/android`. `EndToEndTest` drives the real server. `RelayPhoneProcess` (test sources) is this code as a phone without Android, for the relay's own tests to drive over standard input and output. It reaches only this computer. `./gradlew :server:writeRelayPhoneClasspath` writes its class path to `server/build/relay-phone-classpath.txt`; `RelayPhoneSettings` names the environment it reads and `RelayPhoneLines` the commands and events.
