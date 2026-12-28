package app.receptor.broker

import app.receptor.broker.storage.SqlOAuthStore
import receptor.core.abilities.AbilityId
import receptor.core.events.EventFilter
import receptor.core.events.EventKind

object EventRecordingChecks {
    fun verify(app: BrokerApp): Int {
        check(app.triggers.all().isEmpty()) { "Event recording checks need no triggers" }
        val wasOn = app.prefs.isAbilityOn(AbilityId.MESSAGES)
        val agent = app.ids.short(8)
        app.createTestConnection(agent)
        try {
            app.prefs.setAbility(AbilityId.MESSAGES, false)
            val before = app.events.lastSeq()
            check(app.events.record(EventKind.SMS_RECEIVED) == -1L) { "A text was recorded while Messages was off on the phone" }
            check(app.events.lastSeq() == before) { "A row was written while Messages was off on the phone" }
            check(app.events.record(EventKind.BOOT) > before) { "An event with no ability stopped being recorded" }
            app.prefs.setAbility(AbilityId.MESSAGES, true)
            val after = app.events.lastSeq()
            check(app.events.record(EventKind.SMS_RECEIVED) > after) { "A text wasn't recorded while Messages was on" }
            val seen = app.events.list(agent, before, 0, EventKind.SMS_RECEIVED.type, EventFilter.ALL, 10).map { it.seq }
            check(seen.size == 1 && seen.single() > after) { "The agent saw a text from while Messages was off" }
        } finally {
            app.prefs.setAbility(AbilityId.MESSAGES, wasOn)
            SqlOAuthStore(app.db, app.sandboxes).deleteConnection(agent)
        }
        return 4
    }
}
