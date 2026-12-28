package receptor.core.cli

import kotlinx.coroutines.test.runTest
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.audit.AuditLog
import receptor.core.audit.MemoryAuditStore
import receptor.core.policy.AgentMode
import receptor.core.policy.Answer
import receptor.core.policy.Policy
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MediaCommandTest {
    private val clock = Clock { 0 }
    private val io = FakeIo(clock)
    private val audit = AuditLog(MemoryAuditStore(), clock)
    private val sent = mutableListOf<String>()
    private val prompts = mutableListOf<Description>()
    private var mode = AgentMode.CAREFUL
    private var paused = false
    private var onAsk: () -> Unit = {}
    private var tainted = false
    private val sessions = mutableListOf(Player("Radio"))
    private val policy = Policy({
        prompts += requireNotNull(it.description)
        onAsk()
        Answer.APPROVED
    }, Sessions(clock), object : Settings {
        override fun findAgent(connectionId: String) = mode.settings
        override fun isAgentPaused(connectionId: String) = paused
    }, clock)
    private val playback = object : Playback {
        override fun requireAccess(call: Call) = Unit
        override fun isHidden(packageName: String) = packageName == "test.hidden"
        override fun listSessions() = sessions
        override fun getVolume() = 40
        override fun setVolume(percent: Int) { sent += "$percent%" }
        override suspend fun markUntrusted(call: Call) { tainted = true }
    }
    private val registry = CommandRegistry({}, policy).apply {
        MediaAction.entries.forEach { add(MediaCommand(it, playback) { audit }) }
    }

    private inner class Player(
        override val app: String,
        override val state: Playback.State = Playback.State.PLAYING,
        override val title: String? = null,
        override val artist: String? = null,
        private val unsupported: Set<MediaAction> = setOf(MediaAction.PREVIOUS),
    ) : Playback.Session {
        override val packageName = "test." + app.lowercase()
        override fun supports(action: MediaAction) = action !in unsupported
        override fun requireControlAllowed() = Unit
        override fun isSameSession(other: Playback.Session) = other === this
        override fun send(action: MediaAction) { sent += "$app ${action.command}" }
    }

    private suspend fun media(vararg args: String) =
        registry.dispatch(listOf("media") + args + "--json", Caller("id", "Agent", ""), io)

    @Test fun `status shows null metadata and marks either text field as untrusted`() = runTest {
        mode = AgentMode.READ_ONLY
        assertEquals(Exit.OK, media("status"))
        assertEquals("""{"volume":40,"playing":[{"app":"Radio","package":"test.radio","title":null,"artist":null,"state":"playing"}]}""", io.out.toString().trim())
        assertTrue(!tainted)
        sessions += Player("Player", Playback.State.PAUSED, artist = "Artist")
        assertEquals(Exit.OK, media("status"))
        assertTrue(tainted)
        tainted = false
        sessions.clear()
        sessions += Player("Player", title = "Song")
        assertEquals(Exit.OK, media("status"))
        assertTrue(tainted)
    }

    @Test fun `only a unique player or explicit package receives a supported action`() = runTest {
        sessions += Player("Music", Playback.State.PAUSED)
        assertEquals(Exit.OK, media("pause"))
        sessions += Player("Books")
        assertEquals(Exit.FAILED, media("play"))
        assertTrue(io.err.toString().contains("test.books"))
        assertTrue(io.err.toString().contains("test.radio"))
        assertEquals(Exit.OK, media("play", "--app", "test.music"))
        assertEquals(Exit.UNAVAILABLE, media("previous", "--app", "test.music"))
        assertEquals(Exit.FAILED, media("next", "--app", "test.missing"))
        assertEquals(listOf("Radio media pause", "Music media play"), sent)
        assertTrue(prompts.isEmpty())
    }

    @Test fun `an app that offers no pause while paused is reported as already paused`() = runTest {
        sessions.clear()
        sessions += Player("Radio", Playback.State.PAUSED, unsupported = setOf(MediaAction.PAUSE))
        assertEquals(Exit.UNAVAILABLE, media("pause"))
        assertTrue(io.err.toString().contains("Radio is already paused."))
        sessions[0] = Player("Radio", Playback.State.PLAYING, unsupported = setOf(MediaAction.PLAY, MediaAction.PAUSE))
        assertEquals(Exit.UNAVAILABLE, media("play"))
        assertTrue(io.err.toString().contains("Radio is already playing."))
        assertEquals(Exit.UNAVAILABLE, media("pause"))
        assertTrue(io.err.toString().contains("This app doesn't support media pause."))
        assertTrue(sent.isEmpty())
    }

    @Test fun `controls check mode and pause and record outcomes`() = runTest {
        mode = AgentMode.READ_ONLY
        assertEquals(Exit.DENIED, media("pause"))
        mode = AgentMode.ASK_ME_FIRST
        paused = true
        assertEquals(Exit.UNAVAILABLE, media("play"))
        paused = false
        assertEquals(Exit.OK, media("next"))
        assertEquals(Exit.OK, media("volume", "40"))
        assertEquals(listOf("Skip to the next track", "Set media volume to 40%"), prompts.map { it.title })
        assertEquals(listOf("App" to "Radio"), prompts.first().fields)
        assertEquals(listOf("Radio media next", "40%"), sent)
        assertEquals(setOf("media.play", "media.pause", "media.next", "media.volume"), audit.recent(4).map { it.action }.toSet())
    }

    @Test fun `approval cannot transfer to another session in the same app`() = runTest {
        mode = AgentMode.ASK_ME_FIRST
        onAsk = { sessions[0] = Player("Radio") }
        assertEquals(Exit.UNAVAILABLE, media("pause"))
        assertEquals("Pause Radio", prompts.single().title)
        assertTrue(sent.isEmpty())
    }

    @Test fun `hidden sessions cannot affect status, player selection or the refusal`() = runTest {
        sessions += Player("Hidden", title = "Private")
        assertEquals(Exit.OK, media("status"))
        assertTrue("hidden" !in io.out.toString().lowercase())
        assertTrue(!tainted)
        assertEquals(Exit.OK, media("pause"))
        assertEquals(Exit.FAILED, media("play", "--app", "test.hidden"))
        val hidden = io.err.toString()
        io.err.clear()
        assertEquals(Exit.FAILED, media("play", "--app", "test.missing"))
        assertEquals(hidden, io.err.toString())
        assertEquals(listOf("Radio media pause"), sent)
    }

    @Test fun `a batch cannot preapprove the player before the step runs`() = runTest {
        mode = AgentMode.ASK_ME_FIRST
        val caller = Caller("id", "Agent", "", preApproved = mutableSetOf())
        val command = registry.commands().single { it.name == "media pause" }
        val step = Call(command, Args.parse(emptyList(), command.allOptions()), caller, io) {}
        assertEquals(null, policy.askBatch(step, listOf(step)))
        assertTrue(prompts.isEmpty())
        assertTrue(caller.preApproved!!.isEmpty())
        assertEquals(Exit.OK, registry.dispatch(listOf("media", "pause"), caller, io))
        assertEquals("Pause Radio", prompts.single().title)
    }

    @Test fun `volume takes one percentage and cannot name another stream`() = runTest {
        for (bad in listOf("-1", "101", "2.5", "ringer")) assertEquals(Exit.USAGE, media("volume", bad))
        assertEquals(Exit.USAGE, media("volume", "20", "30"))
        assertEquals(Exit.OK, media("volume", "0"))
        assertEquals(Exit.OK, media("volume", "100"))
        assertEquals(listOf("0%", "100%"), sent)
    }
}
