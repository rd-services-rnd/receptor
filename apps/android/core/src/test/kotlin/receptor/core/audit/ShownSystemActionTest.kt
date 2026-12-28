package receptor.core.audit

import kotlin.test.Test
import kotlin.test.assertEquals

class ShownSystemActionTest {
    private fun entry(action: AuditAction, actor: String = AuditActor.SYSTEM, outcome: String = "ok") =
        AuditEntries.build(1, action.key, actor = actor, outcome = outcome)

    @Test fun `the owner sees only these actions that Receptor records for itself`() {
        val shown = AuditAction.entries.filterNot { ShownSystemAction.isHiddenFromOwner(entry(it, outcome = SignInRefusal.OUTCOME)) }.map { it.key }
        assertEquals(
            listOf("files.ended", "files.download_held", "risk.off", "signin.ended", "signin.refused", "signin.token", "trigger.fire", "update.done", "hosted.give_up", "shell.late_heartbeat", "gateway.usage_limit", "token.refused", "module.off", "module.blocked"),
            shown,
        )
    }

    @Test fun `Receptor starting or refusing a local socket stays off the owner's Activity`() {
        assertEquals(true, ShownSystemAction.isHiddenFromOwner(entry(AuditAction.BROKER_START)))
        assertEquals(true, ShownSystemAction.isHiddenFromOwner(entry(AuditAction.SOCKET_REFUSED, outcome = "denied")))
    }

    @Test fun `a finished sign-in stays hidden and a refused one is shown`() {
        assertEquals(true, ShownSystemAction.isHiddenFromOwner(entry(AuditAction.SIGNIN_TOKEN)))
        assertEquals(ShownSystemAction.SIGNIN_TOKEN, ShownSystemAction.find(entry(AuditAction.SIGNIN_TOKEN, outcome = SignInRefusal.OUTCOME)))
    }

    @Test fun `the rule hides nothing the owner or an agent did`() {
        assertEquals(false, ShownSystemAction.isHiddenFromOwner(entry(AuditAction.BROKER_START, actor = AuditActor.OWNER)))
        assertEquals(false, ShownSystemAction.isHiddenFromOwner(entry(AuditAction.SOCKET_REFUSED, actor = "conn-1")))
    }
}
