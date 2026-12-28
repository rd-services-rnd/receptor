package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals

class ShellAnsweredTest {
    @Test fun onlyAPlainJobListOrKillIsRecognised() {
        listOf("receptor job list", "receptor job list --json", "receptor job kill jabc123", " receptor job kill jabc123\n").forEach {
            assertEquals(true, ShellAnswered.isOnlyJobListOrKill(it), it)
        }
        listOf(
            "receptor job wait jabc123",
            "receptor job log jabc123",
            "receptor job kill",
            "receptor job kill jabc123; sleep 60",
            "receptor job kill jabc123\nsleep 60",
            "receptor job kill \$(sleep 60)",
            "receptor job list & sleep 60",
        ).forEach {
            assertEquals(false, ShellAnswered.isOnlyJobListOrKill(it), it)
        }
    }
}
