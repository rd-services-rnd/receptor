# androidkit

An Android library for code shared by the phone apps. `AndroidImageCodec` decodes, crops and scales images for `view` with `ImageDecoder`. `HostedStore`, `DefaultNetworkFlow`, `PhoneSocketHeadersReader`, `HeartbeatReport` and `WakeLockHold` provide the Android platform edges for hosting the connection server.

`SandboxClient` is the Binder transport to a sandbox, used by `broker/sandbox/CodeSandboxes`. The caller supplies the approval check and the failure recorder.

`PackageDataDirs` reads a package's data directory from Android for `core/files/AppFolders` in the broker. A missing package has no directory.

`ReceptorPeerLookup.find(uid)` reads the packages for a uid and checks each of the app's current signer digests with Android. `core/wire/Peer` decides whether the caller is Receptor Code or a sandbox. The broker's `PeerLookup` uses it. Module calls use `modules/shared/BrokerCaller` for an exact match of the current signer sets.

Rules here. No native binaries, Ktor, UI or app policy.

Tests run with `./gradlew :androidkit:testDebugUnitTest` from `apps/android`.
