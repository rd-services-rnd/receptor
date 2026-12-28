package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class WorkflowConventionTest {
    private val workflows = tree.root.resolve(".github/workflows").listFiles().orEmpty().filter { it.extension in setOf("yml", "yaml") }

    @Test fun `every action is pinned to a full commit`() {
        val actions = workflows.flatMap { file -> Regex("""uses:\s*(\S+)""").findAll(file.readText()).map { "${file.name}: ${it.groupValues[1]}" } }
        requireFound("workflow actions", actions.size, 20)
        assertEquals(emptyList(), actions.filterNot { Regex(""".+@[0-9a-f]{40}""").matches(it) })
    }

    @Test fun `every workflow limits its token to reading by default`() {
        requireFound("workflows", workflows.size, 5)
        assertEquals(emptyList(), workflows.filterNot { Regex("""(?m)^permissions:\n {2}contents: read\n""").containsMatchIn(it.readText()) }.map { it.name })
    }

    @Test fun `no workflow runs a pull request's code with this repository's secrets`() {
        assertEquals(emptyList(), workflows.filter { "pull_request_target" in it.readText() }.map { it.name })
    }

    @Test fun `Gradle builds use the action's open-source cache`() {
        val steps = workflows.flatMap { file -> file.readText().split(Regex("""\n\s*- (?=\w+:)""")).filter { "gradle/actions/setup-gradle@" in it } }
        requireFound("Gradle setup steps", steps.size, 4)
        assertEquals(emptyList(), steps.filterNot { "cache-provider: basic" in it })
    }

    @Test fun `every container image is pinned to its digest`() {
        val images = workflows.flatMap { file -> Regex("""(?m)^\s*(?:container|image):\s*(\S+)$""").findAll(file.readText()).map { it.groupValues[1] } }
        assertEquals(emptyList(), images.filterNot { Regex(""".+@sha256:[0-9a-f]{64}""").matches(it) })
    }
}
