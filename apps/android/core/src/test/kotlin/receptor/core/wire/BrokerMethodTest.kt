package receptor.core.wire

import receptor.core.constantNamesFollowingKeys
import kotlin.test.Test
import kotlin.test.assertEquals

class BrokerMethodTest {
    @Test
    fun `broker methods keep their wire names`() {
        assertEquals(
            listOf(
                "auth.register", "auth.authorize", "auth.poll", "auth.token", "auth.available", "requests.waiting", "call.summary",
                "auth.check", "gateway.reads", "gateway.support", "audit.record", "files.share", "files.upload", "files.uploaded", "trigger.next",
                "trigger.result", "runtime.heartbeat", "grant.end", "grant.create", "grant.extend",
                "gateway.usage_limit", "gateway.link_code", "activity.page", "connection.health", "remote.narrow", "update.feed",
                "egress.policy", "egress.ask", "egress.report",
            ),
            BrokerMethod.entries.map { it.key },
        )
    }

    @Test
    fun `each constant is named after its stored name, so a branch reads as the name it matches`() {
        assertEquals(constantNamesFollowingKeys(BrokerMethod.entries) { it.key }, BrokerMethod.entries.map { it.name })
    }
}
