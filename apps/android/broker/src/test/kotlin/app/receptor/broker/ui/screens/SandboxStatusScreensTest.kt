package app.receptor.broker.ui.screens

import app.receptor.broker.BrokerSourceTree
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SandboxStatusScreensTest {
    @Test fun everyAgentModeAndCustomScreenShowsSandboxSetupStatus() {
        val required = listOf("ModeScreen.kt", "CustomScreen.kt", "ConnectionScreen.kt", "Connected.kt")
        val missing = required.filter { name ->
            val file = BrokerSourceTree.get(name)
            assertTrue(file.isFile, name)
            "AgentSandboxStatus(" !in file.readText()
        }
        assertEquals(emptyList(), missing)
    }

    @Test fun everyScreenThatChangesAgentModeShowsSandboxSetupStatus() {
        val sources = BrokerSourceTree.screens.listFiles()
        val missing = sources.filter { file ->
            val text = file.readText()
            "AgentChange.UseMode(" in text && "AgentSandboxStatus(" !in text
        }.map { it.name }
        assertEquals(emptyList(), missing)
    }
}
