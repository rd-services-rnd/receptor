package app.receptor.broker

import app.receptor.broker.phone.CameraLaunch
import kotlinx.coroutines.runBlocking
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore
import receptor.core.cli.Caller
import receptor.core.cli.CamPhoto
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.modules.screen.ScreenCall
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CameraLaunchTest {
    @Test fun bothScreenGrantsAreRequiredRegardlessOfInstallSource() {
        assertTrue(CameraLaunch.canUseScreen(true, true))
        assertFalse(CameraLaunch.canUseScreen(false, true))
        assertFalse(CameraLaunch.canUseScreen(true, false))
        assertFalse(CameraLaunch.canUseScreen(false, false))
    }

    @Test fun photoUsesOnlyTheEmptyCameraCallWhenReceptorIsInTheBackground() = runBlocking {
        var foreground = false
        var enabled = false
        val launches = mutableListOf<String>()
        val log = AuditLog(MemoryAuditStore(), Clock { 1 })
        val sessions = receptor.core.policy.CameraSessions { 0L }
        val registry = CommandRegistry({}, Gate { sessions.reserve(it); null }).apply {
            add(CamPhoto({ log }, { "test" }, { _, _ ->
                CameraLaunch.open(foreground, { enabled }, { launches += "direct" }) { op, request ->
                    assertEquals(ScreenCall.OPEN_CAPTURE, op)
                    assertEquals(14, op.code)
                    launches += op.encodeRequest(request)
                }
                CamPhoto.Photo(byteArrayOf(1), 1, 1)
            }, {}, sessions))
        }
        suspend fun attempt() = registry.dispatch(listOf("cam", "photo", "--lens", "front", "--out", "private.jpg"), Caller("a", "Agent", ""), ScreenCommandRoutingTest.RecordingIo())
        assertEquals(Exit.UNAVAILABLE, attempt())
        assertTrue(launches.isEmpty())
        enabled = true
        assertEquals(Exit.OK, attempt())
        foreground = true
        enabled = false
        assertEquals(Exit.OK, attempt())
        assertEquals(listOf("{}", "direct"), launches)
    }
}
