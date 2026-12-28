# Layout

**Why:** a reader finds code by the concept it serves. A flat root or a `utils` folder makes every search a guess, and the root package is where Android and Wrangler look for entry points, so anything else there hides them.

- A package names an owner concept from the Map or the Doors table (`health`, `sandbox`, `approval`), never a technical kind (`utils`, `helpers`, `receivers`). A package by kind is Strong.
- Aim for 6 to 25 files a package. A package past 25 is Strong: name the seam it should split along. Past 40 is Blocking.
- Fewer than 4 files stay in their parent package unless the package is a named door. A new package of 4 or 5 files is a Nit.
- The root package is the composition root. In an Android app it holds the classes the manifest names (activities, services, receivers, the tile, the `Application`) and the wiring beside the `Application` (`BrokerApp`, `BrokerLog`). In the relay, `src/` holds only `index.ts` and `env.ts`. Any other new file at those roots is Blocking.
- A JVM library (`core`, `shell`, `server`) has no composition root. Its root package holds only primitives that every package uses (`Clock`, `Ids`, `Clip`). A new file there is Strong unless it is one of those.
- A `receptor` command lives beside the feature it drives (`health/Health.kt`), and `BrokerCommands` registers it. `commands/` holds only the registry, dispatch and the commands about commands (`help`, `status`, `describe`).
- `PackageLayoutConventionTest` enforces the cap, the broker root (derived from the manifest: its components, the `Application` and its log) and the relay root (the Worker's `main` and the file that declares `Env`).
- A move is a behaviour-preserving refactor in its own PR: no edits beyond package and import lines, one area at a time. Check that tests which scan source folders still find their files.
