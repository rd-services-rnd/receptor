# cli

The `receptor` command inside the shell, in Go. It forwards a command line to the broker and prints the answer; it decides nothing itself. It dials the socket its run names in `RECEPTOR_SOCKET`. The sandbox listens there and hands the connection to the broker (`CodeRunBridge` in `../sandbox`). The CLI sends only `{v, op, argv, cwd}`: nothing in it says who is calling. It asks the broker before it runs a local command (`--version`, `job`, `files hash`). The one thing it answers is a fact about the filesystem it can see: the broker sends an absolute path and it says whether that is a file, a folder, missing or other (`path_kind.go`). A path outside the folders this app may read counts as missing, and links are followed before that check.

## File map

| File | Responsibility |
| --- | --- |
| `main.go` | Dial the run's socket, send the hello and choose the file `update install` sends. |
| `broker_session.go` | Act on each reply until the command ends: print output, stream input, write files. |
| `local.go`, `local_commands.go` | Check broker approval, then run `job` and `files hash`. Look up commands and their flags in `local_commands.go`. |
| `broker_reply.go` | Parse the broker’s reply and the file data in it. |
| `file_roots.go` | Resolve paths and check that local reads stay inside allowed roots. |
| `path_kind.go` | Report what exists at a path for the broker. |
| `incoming_file.go` | Create a new file in the home folder and remove it if it's cut off. |
| `saved_job_number.go` | Read a job's saved start time, exit code and process ID. |
| `job_input.go` | Parse job arguments and flags. |
| `wire_names.go`, `cmd/wiregen` | Generated wire constants and their generator. |

Tests: `go vet ./... && go test ./...` from `apps/android/cli`. Dependencies are pinned in `go.mod`.

Wire names come from Kotlin `core/wire/Wire.kt`. Run `go run ./cmd/wiregen` from `apps/android/cli` to regenerate `wire_names.go`. `TestWireNamesAreGeneratedFromKotlin` fails when the checked-in Go constants drift. `wire_snapshot_test.go` lists the values each frame must keep.
