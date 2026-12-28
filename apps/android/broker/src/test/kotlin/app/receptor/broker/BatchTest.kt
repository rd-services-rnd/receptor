package app.receptor.broker

import app.receptor.broker.commands.Batch
import kotlinx.coroutines.runBlocking
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Reason
import receptor.core.files.PathKind
import receptor.core.policy.AgentMode
import receptor.core.policy.Answer
import receptor.core.policy.ConfirmRequest
import receptor.core.policy.Policy
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BatchTest {
    private val presentFile = "/storage/emulated/0/Download/report.pdf"
    private val goneFile = "/storage/emulated/0/Download/gone.txt"

    private class Run(
        val exit: Int,
        val io: PathIo,
        val fixture: FilesShareFixture,
        val requests: List<ConfirmRequest>,
        val recorded: List<Pair<String, String?>>,
    )

    private fun runBatch(steps: String, kinds: MutableMap<String, PathKind>, isAnswering: Boolean = true, onAsk: () -> Unit = {}): Run {
        val fixture = FilesShareFixture()
        val requests = mutableListOf<ConfirmRequest>()
        val recorded = mutableListOf<Pair<String, String?>>()
        val clock = Clock { 0 }
        val careful = object : Settings {
            override fun findAgent(connectionId: String) = AgentMode.CAREFUL.settings.copy(asksAfterReading = false)
            override fun isAgentPaused(connectionId: String) = false
        }
        val policy = Policy({ request -> requests += request; onAsk(); Answer.APPROVED }, Sessions(clock), careful, clock)
        val registry = CommandRegistry({}, policy)
        registry.add(fixture.command)
        registry.add(Batch({ registry }, { call, _, failure -> recorded += Policy.commandLine(call) to failure?.reason }, { policy }))
        val io = PathIo(kinds, isAnswering = isAnswering, stdinText = steps)
        val caller = fixture.caller
        val exit = runBlocking { registry.dispatch(listOf("batch"), caller, io) }
        return Run(exit, io, fixture, requests, recorded)
    }

    @Test fun aStepWithNothingAtItsPathIsRefusedBeforeTheOwnerIsAskedAndNothingRuns() {
        val run = runBatch("files share $goneFile", mutableMapOf())
        assertEquals(Reason.NOT_FOUND.exit, run.exit)
        assertEquals("receptor batch: not-found: Step 1 (files share): No file or folder at $goneFile.\n", run.io.err.toString())
        assertEquals("", run.io.out.toString())
        assertEquals(emptyList(), run.requests)
        assertEquals(emptyList(), run.fixture.links)
        assertEquals(emptyList(), run.recorded.filter { it.first.startsWith("receptor files share") })
    }

    @Test fun theRefusalNamesTheStepThatHasNothingAtItsPathAndNoEarlierStepRuns() {
        val run = runBatch("files share $presentFile\nfiles share $goneFile", mutableMapOf(presentFile to PathKind.FILE))
        assertEquals(Reason.NOT_FOUND.exit, run.exit)
        assertEquals("receptor batch: not-found: Step 2 (files share): No file or folder at $goneFile.\n", run.io.err.toString())
        assertEquals(emptyList(), run.requests)
        assertEquals(emptyList(), run.fixture.links)
    }

    @Test fun aStepWhoseCommandGetsNoAnswerAboutItsPathIsRefusedAsUnavailableBeforeTheOwnerIsAsked() {
        val run = runBatch("files share $presentFile", mutableMapOf(presentFile to PathKind.FILE), isAnswering = false)
        assertEquals(Reason.UNAVAILABLE.exit, run.exit)
        assertEquals(
            "receptor batch: unavailable: Step 1 (files share): The receptor command gave no answer about $presentFile; this receptor binary may be out of date.\n",
            run.io.err.toString(),
        )
        assertEquals(emptyList(), run.requests)
        assertEquals(emptyList(), run.fixture.links)
    }

    @Test fun aStepWhosePathIsThereIsAskedOnceAndGetsItsLinkAfterBeingCheckedTwice() {
        val run = runBatch("files share $presentFile", mutableMapOf(presentFile to PathKind.FILE))
        assertEquals(Exit.OK, run.exit)
        assertEquals(1, run.requests.size)
        assertEquals(listOf(presentFile), run.fixture.links.map { it.path })
        assertEquals(listOf(presentFile, presentFile), run.io.pathsAsked)
        assertTrue(run.io.out.toString().startsWith("1 ok       files share $presentFile\n"), run.io.out.toString())
    }

    @Test fun aPathThatIsGoneByTheTimeTheOwnerApprovesIsRefusedWhenItsStepRunsAndMakesNoLink() {
        val kinds = mutableMapOf(presentFile to PathKind.FILE)
        val run = runBatch("files share $presentFile", kinds, onAsk = { kinds.remove(presentFile) })
        assertEquals(Reason.NOT_FOUND.exit, run.exit)
        assertEquals(1, run.requests.size)
        assertEquals(listOf(presentFile, presentFile), run.io.pathsAsked)
        assertEquals("receptor files share: not-found: No file or folder at $presentFile.\n", run.io.err.toString())
        assertTrue(run.io.out.toString().startsWith("1 failed   files share $presentFile (exit ${Reason.NOT_FOUND.exit})\n"), run.io.out.toString())
        assertEquals(emptyList(), run.fixture.links)
        assertEquals(listOf("receptor files share $presentFile" to Reason.NOT_FOUND.key), run.recorded)
    }
}
