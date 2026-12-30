package receptor.core.audit

import receptor.core.constantNamesFollowingKeys
import kotlin.test.Test
import kotlin.test.assertEquals

class AuditActionTest {
    @Test
    fun `audit actions keep their stored names`() {
        assertEquals(
            listOf(
                "loc.fix", "files.download", "files.fetch", "files.request", "perms.request", "files.share_approved", "files.share_on", "files.share_off", "photos.share_on", "photos.share_off",
                "photos.search_on", "photos.search_off", "photos.index_clear",
                "files.upload", "files.ended", "files.download_held", "trigger.result", "trigger.add", "trigger.remove",
                "app_pin.saved", "app_pin.moved", "app_pin.forgotten", "app_pin.no_pad", "app_pin.used", "settings.wake_and_ask",
                "unlock.pin_saved", "unlock.pin_moved", "unlock.pin_forgotten", "unlock.failed", "unlock.asked", "unlock.swipe", "unlock.no_pad",
                "risk.on", "risk.off", "risk.used", "denylist.add", "denylist.remove", "sms.refused", "sms.send", "call.dial",
                "notif.reply", "signin", "signin.handed_back", "signin.replaced", "signin.ended", "signin.refused", "signin.token", "confirm", "app.allow",
                "app.access", "app.remove", "trigger.skip", "trigger.throttled", "trigger.dropped", "trigger.fire", "socket.refused",
                "asking.on", "asking.off", "mode.set", "connection.rename", "broker.start", "update.done", "update.start", "shell.install",
                "sandbox.install", "sandbox.delete", "sandbox.limit",
                "access.pause", "access.resume", "cmd",
                "disconnect.all", "revoke", "undo", "ability.on", "ability.off", "allowlist.add", "allowlist.remove", "hosted.give_up",
                "runtime.exec", "runtime.view", "shell.late_heartbeat", "gateway.usage_limit", "access_key.created", "web_address.set", "web_address.removed", "gateway.sign_in",
                "agent.pause", "agent.resume", "remote.pause", "remote.pause_agent", "remote.revoke", "remote.disconnect_all", "token.refused",
                "site.allow", "site.remove", "site.block", "site.unblock", "net.reached", "net.blocked",
                "module.on", "module.off", "module.blocked", "notif.post", "cam.photo", "photos.save",
                "contacts.add", "contacts.edit", "contacts.delete", "calendar.add", "calendar.edit", "calendar.delete",
                "media.play", "media.pause", "media.next", "media.previous", "media.volume",
            ),
            AuditAction.entries.map { it.key },
        )
    }

    @Test
    fun `old sign-in replacement rows remain readable`() {
        assertEquals("signin.replaced", AuditAction.find("signin.replaced")?.key)
    }

    @Test
    fun `runtime actions carry the runtime prefix and the tool name`() {
        assertEquals("runtime.exec", AuditAction.buildFromRuntime("exec"))
        assertEquals(true, AuditAction.isFromRuntime("runtime.anything"))
        assertEquals(false, AuditAction.isFromRuntime("cmd"))
    }

    @Test
    fun `a typed record stores the action's name`() {
        val log = AuditLog(MemoryAuditStore(), receptor.core.Clock { 1L })
        assertEquals("risk.on", log.record("owner", AuditAction.RISK_ON, "Codes").action)
    }

    @Test
    fun `each constant is named after its stored name, so a branch reads as the name it matches`() {
        assertEquals(constantNamesFollowingKeys(AuditAction.entries) { it.key }, AuditAction.entries.map { it.name })
    }
}
