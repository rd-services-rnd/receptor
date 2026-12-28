# shell

## Where to look

| Files | Responsibility |
| --- | --- |
| `Shell`, `ShellConfig`, `ExecResult`, `JobInfo` | Start processes, collect results and track background jobs. |
| `BundledTools`, `ShellPath`, `BundledLinks` | Prepare home and temporary folders, put `~/bin` last on `PATH` and repair links before each process. |
| `FileView`, `View`, `FileRoots` | Read files, slice text and limit accessible folders. Apps supply `ImageCodec`. MCP wording lives in `server/FileViewer`. |
| `SandboxRunner`, `SandboxRunBinding` | Stream a run’s frames and cancel work on stream loss or host death. |
| `RunAttribution`, `ProcessStat` | Check the peer UID, session and process start time against the job. |
| `SandboxFiles` | Handle file reads, writes, usage and wipes. |
| `HomeArchive`, `TarHeader`, `FileTrees` | Transfer homes as tar streams and walk or delete trees without following links. |

The sandbox app runs every process through this module, and `server` uses its file types, so a rule about how a process runs has one home.

Rules here: no Android imports, no Ktor, no `receptor.server` imports. Time limits and ids come from the caller.

Tests: `./gradlew :shell:test` from `apps/android`.
