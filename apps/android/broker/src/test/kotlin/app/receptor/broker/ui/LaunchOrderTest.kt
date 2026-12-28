package app.receptor.broker.ui

import app.receptor.broker.apps.openIntent
import app.receptor.broker.apps.openIntentOrAppInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LaunchOrderTest {
    @Test fun `openIntent tries only the link when there are no fallbacks`() {
        val attempts = mutableListOf<String>()
        assertFalse(openIntent("view", emptyList()) { attempts.addAll(it); false })
        assertEquals(listOf("view"), attempts)
    }

    @Test fun `openIntent tries only the supplied intents in order`() {
        val attempts = mutableListOf<String>()
        assertTrue(openIntent("market", listOf("web", "browser")) { attempts.addAll(it) })
        assertEquals(listOf("market", "web", "browser"), attempts)
    }

    @Test fun `openIntentOrAppInfo appends Receptor's App Info after every supplied fallback`() {
        val attempts = mutableListOf<String>()
        assertTrue(openIntentOrAppInfo("page", listOf("list", "settings"), "app-info") { attempts.addAll(it) })
        assertEquals(listOf("page", "list", "settings", "app-info"), attempts)
    }
}
