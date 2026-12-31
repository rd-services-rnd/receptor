package app.receptor.broker

import app.receptor.broker.agents.OwnerConfirmation
import receptor.core.cli.Outbound
import receptor.core.policy.AgentChange
import receptor.core.policy.AgentMode
import receptor.core.policy.AgentRecord
import receptor.core.policy.InternetAccess
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class OwnerPermissionWritesRacesTest : OwnerPermissionWritesFixture() {
    @Test fun aSetupThatFinishesAfterTheRecordChangedSavesAndRecordsNothing() {
        startFrom(AgentMode.READ_ONLY)
        setupSucceeds = false
        val told = mutableListOf<String>()
        writes.ask(AgentChange.UseMode(AgentMode.TRUSTED), ownerWho(fingerprints = true)) { told += "applied" }
        record = AgentRecord.build(AgentMode.ASK_ME_FIRST)
        events.clear()
        startServer(pendingSetups.single())
        assertEquals(AgentRecord.build(AgentMode.ASK_ME_FIRST), record)
        assertEquals(emptyList(), events)
        assertEquals(emptyList(), told)
    }

    @Test fun aSetupThatFinishesAfterTheConnectionWasDeletedSavesAndRecordsNothing() {
        startFrom(AgentMode.READ_ONLY)
        setupSucceeds = false
        writes.ask(AgentChange.UseMode(AgentMode.TRUSTED), ownerWho(fingerprints = true))
        record = null
        events.clear()
        startServer(pendingSetups.single())
        assertNull(record)
        assertEquals(emptyList(), events)
    }

    @Test fun aSignInSetupThatFinishesAfterTheRecordChangedSavesAndRecordsNothing() {
        startFrom(AgentMode.READ_ONLY)
        setupSucceeds = false
        writes.moveToSignInMode(AgentMode.TRUSTED) { _, _ -> }
        record = AgentRecord.build(AgentMode.CAREFUL)
        events.clear()
        startServer(pendingSetups.single())
        assertEquals(AgentRecord.build(AgentMode.CAREFUL), record)
        assertEquals(emptyList(), events)
    }

    @Test fun savingCustomSettingsCancelsARunningSetup() {
        startFrom(AgentMode.TRUSTED)
        setupSucceeds = false
        writes.ask(AgentChange.UseMode(AgentMode.FULL_ACCESS), ownerWho(fingerprints = true))
        events.clear()
        writes.ask(AgentChange.SetAsking(Outbound.TEXTS, true), ownerWho(fingerprints = false))
        writes.ask(AgentChange.SetAnyApp(false), ownerWho(fingerprints = false))
        writes.ask(AgentChange.SetAsksAfterReading(false), ownerWho(fingerprints = true))
        writes.ask(AgentChange.SetInternet(InternetAccess.ALLOWED_SITES), ownerWho(fingerprints = true))
        assertEquals(
            listOf(
                "cancel setup",
                "save",
                "single ${AgentChange.SetAsking(Outbound.TEXTS, true)}",
                "save",
                "single ${AgentChange.SetAnyApp(false)}",
                "fingerprint",
                "save",
                "single ${AgentChange.SetAsksAfterReading(false)}",
                "fingerprint",
                "save",
                "single ${AgentChange.SetInternet(InternetAccess.ALLOWED_SITES)}",
            ),
            events,
        )
        assertEquals(0, pendingSetups.size)
    }

    @Test fun aCodeStoppingChangeWhileASetupRunsCancelsTheSetupBeforeItSaves() {
        startFrom(AgentMode.TRUSTED)
        setupSucceeds = false
        writes.ask(AgentChange.UseMode(AgentMode.FULL_ACCESS), ownerWho(fingerprints = true))
        events.clear()
        writes.ask(AgentChange.UseMode(AgentMode.CAREFUL), ownerWho(fingerprints = false))
        assertEquals(listOf("shell-off", "cancel setup", "save", "mode.set Claude: Trusted to Careful"), events)
        assertEquals(emptyList(), pendingSetups)
    }

    @Test fun movingDownWhileASetupRunsCancelsTheSetupBeforeTheFilesAreKept() {
        startFrom(AgentMode.TRUSTED)
        setupSucceeds = false
        hasSandbox = true
        writes.ask(AgentChange.SetInternet(InternetAccess.ANY_SITE), ownerWho(fingerprints = true))
        events.clear()
        writes.ask(AgentChange.UseMode(AgentMode.CAREFUL), ownerWho(fingerprints = false, keepsFiles = true))
        assertEquals(listOf("files sheet to careful", "cancel setup", "keep", "save", "mode.set Claude: Trusted to Careful"), events)
    }

    @Test fun choosingAnotherCodeModeWhileASetupRunsSaysSoAndAsksForNothing() {
        startFrom(AgentMode.READ_ONLY)
        setupSucceeds = false
        writes.ask(AgentChange.UseMode(AgentMode.TRUSTED), ownerWho(fingerprints = true))
        events.clear()
        writes.ask(AgentChange.UseMode(AgentMode.AUTOPILOT), ownerWho(fingerprints = true))
        assertEquals(listOf("setup still running"), events)
        startServer(pendingSetups.single())
        assertEquals(AgentRecord.build(AgentMode.TRUSTED), record)
    }

    @Test fun turningOnInternetWhileASetupRunsSaysSoAndAsksForNothing() {
        startFrom(AgentMode.TRUSTED)
        setupSucceeds = false
        writes.ask(AgentChange.SetInternet(InternetAccess.ANY_SITE), ownerWho(fingerprints = true))
        events.clear()
        writes.ask(AgentChange.SetInternet(InternetAccess.ANY_SITE), ownerWho(fingerprints = true))
        assertEquals(listOf("setup still running"), events)
        assertEquals(1, pendingSetups.size)
    }

    @Test fun aChangeConfirmedAfterTheRecordChangedSavesAndRecordsNothing() {
        startFrom(AgentMode.CAREFUL)
        var confirm: () -> Unit = {}
        val owner = object : OwnerConfirmation by ownerWho(fingerprints = false) {
            override fun askFingerprint(then: () -> Unit) {
                confirm = then
            }
        }
        writes.ask(AgentChange.SetAsking(Outbound.TEXTS, false), owner)
        record = AgentRecord.build(AgentMode.READ_ONLY)
        confirm()
        assertEquals(AgentRecord.build(AgentMode.READ_ONLY), record)
        assertEquals(emptyList(), events)
    }
}
