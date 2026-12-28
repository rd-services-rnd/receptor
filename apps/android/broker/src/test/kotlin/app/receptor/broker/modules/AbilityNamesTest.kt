package app.receptor.broker.modules

import app.receptor.broker.abilities.Abilities
import app.receptor.broker.abilities.AbilitySwitches
import app.receptor.broker.BrokerApp
import app.receptor.broker.events.EventJournal
import app.receptor.broker.events.Events
import app.receptor.broker.events.EventsList
import app.receptor.broker.PathIo
import app.receptor.broker.phone.SmsSend
import kotlinx.coroutines.runBlocking
import receptor.core.abilities.AbilityChoice
import receptor.core.abilities.AbilityId
import receptor.core.audit.AgentAuditDetail
import receptor.core.audit.AuditAction
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.events.EventFilter
import receptor.core.policy.AgentAbilityChange
import receptor.core.policy.PhoneSwitchChange
import receptor.core.prefs.StoredPerson
import kotlin.test.Test
import kotlin.test.assertEquals

internal class AbilityNamesTest : ModuleTestBase() {
    private val app = BrokerApp().also { app ->
        BrokerApp::class.java.getDeclaredField("modules").apply { isAccessible = true }.set(app, modules)
    }
    private val caller = Caller("agent", "Agent", "")
    private val recorded = mutableListOf<Pair<AuditAction, String>>()
    private val switches = AbilitySwitches({ _, _ -> }, { app.features }) { action, detail -> recorded += action to detail }

    private val emptyJournal = object : EventJournal {
        override fun lastSeq() = 0L
        override fun list(connectionId: String, afterSeq: Long, sinceMs: Long, type: String?, filter: EventFilter, limit: Int) =
            emptyList<Events.Event>()
        override suspend fun wait(connectionId: String, afterSeq: Long, type: String?, filter: EventFilter, timeoutMs: Long, limit: Int) =
            emptyList<Events.Event>()
    }

    private suspend fun approveTexts() {
        packages.add(TEXTS, declaration("texts/1"))
        approve(TEXTS)
    }

    private suspend fun approveScreen() {
        packages.add(SCREEN, screenDeclaration())
        approve(SCREEN)
    }

    private suspend fun listEventsWithout(ability: AbilityId): String {
        val commands = CommandRegistry({}, Gate { null }).apply {
            add(EventsList(app, { emptyJournal }) { AbilityId.entries.toSet() - ability })
        }
        val io = PathIo(emptyMap())
        commands.dispatch(listOf("events", "list"), caller, io)
        return io.err.toString()
    }

    @Test fun eventsLeftOutAreNamedAsTheScreensNameThem() = runBlocking<Unit> {
        approveTexts()

        assertEquals("Left out: events from Messages (off).\n", listEventsWithout(AbilityId.MESSAGES))
    }

    @Test fun screenEventsLeftOutAreNamedRatherThanFailing() = runBlocking<Unit> {
        approveScreen()

        assertEquals("Left out: events from Screen (off).\n", listEventsWithout(AbilityId.SCREEN))
    }

    @Test fun abilityAuditEntriesUseTheNameInForce() = runBlocking<Unit> {
        approveTexts()

        switches.saveAndRecord(PhoneSwitchChange.SetAbility(AbilityId.MESSAGES, true))
        AbilitySwitches.recordAgentChange("Sam", AgentAbilityChange(AbilityId.MESSAGES, false), app.features) { action, detail ->
            recorded += action to detail
        }

        assertEquals(
            listOf(
                AuditAction.ABILITY_ON to "Messages",
                AuditAction.ABILITY_OFF to AgentAuditDetail("Sam", "Messages").toStored(),
            ),
            recorded,
        )
    }

    @Test fun aScreenSwitchIsRecordedWithOrWithoutTheModule() = runBlocking<Unit> {
        switches.saveAndRecord(PhoneSwitchChange.SetAbility(AbilityId.SCREEN, false))
        approveScreen()
        switches.saveAndRecord(PhoneSwitchChange.SetAbility(AbilityId.SCREEN, true))

        assertEquals(listOf(AuditAction.ABILITY_OFF to "Screen", AuditAction.ABILITY_ON to "Screen"), recorded)
    }

    @Test fun aTextRefusalNamesMessages() = runBlocking<Unit> {
        approveTexts()
        val gate = Gate { call -> Abilities.check(call, app.features, "Sam", { AbilityChoice.build(false, true) }) {} }
        val send = SmsSend(
            { StoredPerson("Sam", "+61000000000") }, { "Sam" }, { it }, { false }, { false }, { _, _ -> },
            { _, _, _, _ -> }, {}, { _, _ -> },
        )
        val commands = CommandRegistry({}, gate).apply { add(send) }
        val io = PathIo(emptyMap())

        commands.dispatch(listOf("sms", "send", "Sam", "Hi"), caller, io)

        assertEquals(
            "receptor sms send: ability-off: Messages is off.\nhint: Sam can turn it on in Receptor, under Abilities, Messages. " +
                "Receptor has shown them that you tried.\n",
            io.err.toString(),
        )
    }
}
