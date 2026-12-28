package receptor.conventions

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail

class PublishedTextConventionTest {
    @Test fun `docs, site sources, Markdown, workflows and config name nothing on the local banned words list`() {
        val files = tree.filesOf(SourceTree.PUBLISHED_TEXT)
        requireFound("published text files", files.size, 40)
        val words = LocalBannedWords.read(tree.root)
        val problems = files.flatMap { file ->
            words.listMatchingLines(file.text).map { "${file.path}:$it matches the local banned words list. Use a placeholder." }
        }
        if (problems.isNotEmpty()) fail(problems.joinToString("\n"))
    }

    @Test fun `the published text scope covers docs, site sources, Markdown, workflows and config and skips local-only files`() {
        val root = Files.createTempDirectory("published").toFile()
        try {
            val included = listOf(
                "README.md", "broker/AGENTS.md", "docs/architecture.md", "docs/reference.html", "docs/example.py",
                "docs/data.tsv", "docs/example.sh", "docs/guide.txt", "docs/diagram.svg",
                "site/src/pages/index.html", "site/src/docs/setup.html", "site/src/partials/footer",
                "site/src/assets/main.css", "site/src/assets/main.js", "site/src/assets/_headers",
                ".github/workflows/build.yml", "relay/wrangler.toml", "relay/package.json", "gradle.properties",
            )
            val excluded = listOf(
                "broker/src/main/A.kt", "cli/main.go", "local.properties", ".claude/settings.local.json", "relay/.dev.vars",
                LocalBannedWords.PATH, "docs/ux/shots/round-1/README.md", "broker/build/out.md", "relay/node_modules/x/package.json",
                "site/dist/index.html", "site/dist/config.json", "site/src/assets/image.webp", "docs/image.png",
                "site/src/local.properties", "docs/settings.local.json",
            )
            (included + excluded).forEach { root.resolve(it).apply { parentFile.mkdirs() }.writeText("x\n") }
            assertEquals(included.sorted(), SourceTree(root).publishedTextFiles().map { it.path })
        } finally {
            root.deleteRecursively()
        }
    }
}
