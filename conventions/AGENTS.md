# conventions

Tests that hold the whole repository to `AGENTS.md`. Each test that walks files asserts it found at least a stated number, so a moved folder fails instead of passing silently.

## Tests by concern

| Concern | Tests |
| --- | --- |
| Source discovery and boundaries | `SourceTreeTest`, `LayeringConventionTest`, `CoreSourcesConventionTest`, `AppleCryptoConventionTest` |
| Build and repository settings | `DependencyPinningTest`, `GradlePropertiesConventionTest`, `RepositoryNameConventionTest`, `WorkflowConventionTest` |
| File size, package layout and regular expressions | `FileSizeConventionTest`, `PackageLayoutConventionTest`, `PackageLayoutTest`, `RegexBracesConventionTest` |
| Android manifests and permissions | `PlayManifestTest`, `ReceptorPermissionConventionTest`, `PermissionTimerConventionTest` |
| iPhone system callbacks | `SystemCallbackConventionTest` |
| Owner authentication and PINs | `FingerprintConventionTest`, `SavedPinConventionTest` |
| Owner wording and page themes | `OwnerCopyConventionTest`, `PageThemeConventionTest`, `ThemeConstantsTest` |
| Published text and local exclusions | `PublishedTextConventionTest`, `LocalBannedWordsTest` |
| Comment rules and audit | `CommentConventionTest`, `CommentAuditTest`, `BannedCommentTest` |
| Comment lexers | `CStyleCommentsTest`, `HashLineCommentsTest`, `KotlinCommentsTest`, `ShellCommentsTest` |

## Register a module

1. Add the module name and repository path to `ModuleFolder`.
2. Check that `SourceTree` finds its sources and build files. Pin any new discovery rule in `SourceTreeTest`.
3. For a Gradle project, add its permitted imports and project dependencies to `LayeringConventionTest`. Check both directions against the root dependency map.
4. Run the full suite below.

## Comment checks

The comment check:

- **Scope.** `CommentConventionTest` checks Kotlin sources, Gradle scripts, Go (`cli`), TypeScript (`relay`) and shell scripts (`*.sh`), each with a lexer beside `KotlinComments`: strings, regex literals and heredocs don't trip it. Manifest and resource XML, R8 keep rules and workflow YAML may keep a one-line reason where no test can hold it; the same test holds them to one line and the banned list. Python scripts and `services/relay/wrangler.toml` have no comment check yet.
- **Exempt from the budget:** tool directives in their own language (`//noinspection`, `//ktlint`, `//detekt`, `//@formatter` in Kotlin, `//go:` in Go, `// @ts-` and `/// <reference` in TypeScript, a shebang on line 1, `# shellcheck`), though the banned list still applies to their text; `@Suppress` and `@file:` are annotations, not comments. The repository has no licence headers, generated or vendored Kotlin today; adding any needs a named exemption in `CommentAudit` and its test.

A failing test here is fixed in the code it points at. Never widen a pattern or add an allowlist entry to pass.

Tests: `apps/android/gradlew -p conventions test` from the repository root. This is a standalone Gradle build that shares the Android build's wrapper (`apps/android/gradlew`) and version catalogue (`apps/android/gradle/libs.versions.toml`). Its `gradle.properties` repeats the Android build's `org.gradle.*` lines, and a test keeps the two equal.
