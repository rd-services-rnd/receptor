package app.receptor.broker

import app.receptor.broker.phone.FilesShare
import app.receptor.broker.remote.Links
import kotlinx.coroutines.runBlocking
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.files.AppFolders
import receptor.core.files.FileLinkAddress
import receptor.core.files.DeviceTransfer
import receptor.core.files.LinkKind
import receptor.core.sandbox.SandboxAssignment
import receptor.core.gateway.GatewayRoute
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.cli.Args
import receptor.core.cli.Call
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Tier
import receptor.core.files.PathKind
import receptor.core.policy.AgentMode
import receptor.core.policy.Policy
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class FilesShareTest {
    private val sandboxFile = "/data/user/0/app.receptor.sandbox.offline1/files/home/report.pdf"
    private val outsideFile = "/storage/emulated/0/Download/report.pdf"

    private fun share(fixture: FilesShareFixture, io: PathIo, vararg rest: String): Int =
        runBlocking { fixture.registry.dispatch(listOf("files", "share") + rest, fixture.caller, io) }

    @Test fun aPathWithNothingThereIsRefusedAsNotFoundAndMakesNoLink() {
        val fixture = FilesShareFixture()
        val io = PathIo(emptyMap())
        assertEquals(Reason.NOT_FOUND.exit, share(fixture, io, "/data/gone.txt"))
        assertEquals("receptor files share: not-found: No file or folder at /data/gone.txt.\n", io.err.toString())
        assertEquals("", io.out.toString())
        assertEquals(emptyList(), fixture.links)
    }

    @Test fun theRefusalIsJsonWhenAskedAndStillHasNoHint() {
        val fixture = FilesShareFixture()
        val io = PathIo(emptyMap())
        assertEquals(Reason.NOT_FOUND.exit, share(fixture, io, "/data/gone.txt", "--json"))
        assertEquals("{\"error\":\"not-found\",\"message\":\"No file or folder at /data/gone.txt.\",\"exit\":1}\n", io.err.toString())
        assertEquals(emptyList(), fixture.links)
    }

    @Test fun somethingThatIsNeitherAFileNorAFolderIsRefusedTheSameWay() {
        val fixture = FilesShareFixture()
        val io = PathIo(mapOf("/data/pipe" to PathKind.OTHER))
        assertEquals(Reason.NOT_FOUND.exit, share(fixture, io, "/data/pipe"))
        assertEquals("receptor files share: not-found: No file or folder at /data/pipe.\n", io.err.toString())
        assertEquals(emptyList(), fixture.links)
    }

    @Test fun aFileThatIsThereGetsALink() {
        val fixture = FilesShareFixture()
        val io = PathIo(mapOf(outsideFile to PathKind.FILE))
        assertEquals(Exit.OK, share(fixture, io, outsideFile, "--json"))
        assertEquals(listOf(outsideFile), fixture.links.map { it.path })
        assertTrue(io.out.toString().contains("\"url\":\"http://phone.test:8977/f/${fixture.links.single().token}/report.pdf\""), io.out.toString())
        assertEquals("", io.err.toString())
    }

    @Test fun aLinkKeepsTheContentThatWasThereWhenTheOwnerWasAsked() {
        val fixture = FilesShareFixture()
        assertEquals(Exit.OK, share(fixture, PathIo(mapOf(outsideFile to PathKind.FILE)), outsideFile))
        assertEquals("before", fixture.links.single().contentStamp)
    }

    @Test fun aFileThatChangesWhileTheOwnerIsAskedGetsNoLink() {
        lateinit var fixture: FilesShareFixture
        fixture = FilesShareFixture(gate = Gate { fixture.contentStamp = "after"; null })
        val io = PathIo(mapOf(outsideFile to PathKind.FILE))
        assertEquals(Reason.FAILED.exit, share(fixture, io, outsideFile))
        assertEquals("receptor files share: failed: The file or folder changed before the link was made. Share it again.\n", io.err.toString())
        assertEquals(emptyList(), fixture.links)
    }

    @Test fun aFolderThatIsThereGetsALink() {
        val fixture = FilesShareFixture()
        val io = PathIo(mapOf("/storage/emulated/0/DCIM" to PathKind.FOLDER))
        assertEquals(Exit.OK, share(fixture, io, "/storage/emulated/0/DCIM"))
        assertEquals(listOf("/storage/emulated/0/DCIM"), fixture.links.map { it.path })
    }

    @Test fun theBrokerAsksAboutTheResolvedAbsolutePath() {
        val fixture = FilesShareFixture()
        val io = PathIo(
            mapOf("/work/sub/a.txt" to PathKind.FILE, "/home/shell/b.txt" to PathKind.FILE, "/work/c.txt" to PathKind.FILE),
            cwd = "/work/sub", home = "/home/shell",
        )
        assertEquals(Exit.OK, share(fixture, io, "a.txt"))
        assertEquals(Exit.OK, share(fixture, io, "~/b.txt"))
        assertEquals(Exit.OK, share(fixture, io, "../sub/../c.txt"))
        assertEquals(listOf("/work/sub/a.txt", "/home/shell/b.txt", "/work/c.txt"), io.pathsAsked)
    }

    @Test fun theCheckRunsBeforeTheOwnerCanBeAsked() {
        val fixture = FilesShareFixture()
        val gone = PathIo(emptyMap())
        share(fixture, gone, outsideFile)
        assertEquals(emptyList(), fixture.tiersAsked)
        val there = PathIo(mapOf(outsideFile to PathKind.FILE))
        share(fixture, there, outsideFile)
        assertEquals(listOf(Tier.OUTBOUND), fixture.tiersAsked)
    }

    @Test fun sharingUsesTheReadTierOnlyForTheOwnStorageOfAnAgentWithOnlineCode() {
        val online = FilesShareFixture(sandbox = SandboxSlot.ONLINE1)
        val offline = FilesShareFixture()
        val noCode = FilesShareFixture(sandbox = null)
        val onlineFile = sandboxFile.replace("offline1", "online1")
        val frontFile = "/data/user/0/app.receptor.broker/files/agents/${noCode.caller.connectionId}/home/report.pdf"
        val io = PathIo(mapOf(onlineFile to PathKind.FILE, sandboxFile to PathKind.FILE, frontFile to PathKind.FILE, outsideFile to PathKind.FILE))
        assertEquals(Exit.OK, share(online, io, onlineFile))
        assertEquals(Exit.OK, share(online, io, outsideFile))
        assertEquals(Exit.OK, share(offline, io, sandboxFile))
        assertEquals(Exit.OK, share(noCode, io, frontFile))
        assertEquals(listOf(Tier.READ, Tier.OUTBOUND), online.tiersAsked)
        assertEquals(listOf(Tier.OUTBOUND), offline.tiersAsked)
        assertEquals(listOf(Tier.OUTBOUND), noCode.tiersAsked)
    }

    @Test fun aReadOnlyAgentIsRefusedASharedLinkToAFileInItsOwnHome() {
        val readOnly = object : Settings {
            override fun findAgent(connectionId: String) = AgentMode.READ_ONLY.settings
            override fun isAgentPaused(connectionId: String) = false
        }
        val fixture = FilesShareFixture(sandbox = null, gate = Policy({ error("Unexpected request") }, Sessions(Clock { 0 }), readOnly, Clock { 0 }))
        val frontFile = "/data/user/0/app.receptor.broker/files/agents/${fixture.caller.connectionId}/home/apps.tsv"
        val io = PathIo(mapOf(frontFile to PathKind.FILE))
        assertEquals(Exit.DENIED, share(fixture, io, frontFile))
        assertEquals(
            "receptor files share: read-only: This agent is set to Read only.\nhint: The owner can change it in Receptor, on Test's page.\n",
            io.err.toString(),
        )
        assertEquals("", io.out.toString())
        assertEquals(emptyList(), fixture.links)
    }

    @Test fun aConnectionWithoutCodeCannotShareAnotherFrontHome() {
        val fixture = FilesShareFixture(sandbox = null)
        val other = "/data/user/0/app.receptor.broker/files/agents/other/home/report.pdf"
        val io = PathIo(mapOf(other to PathKind.FILE))
        assertEquals(Reason.NOT_FOUND.exit, share(fixture, io, other))
        assertEquals(emptyList(), io.pathsAsked)
        assertEquals(emptyList(), fixture.links)
    }

    @Test fun anotherAppsPrivateStorageCannotBeSharedFromASandbox() {
        val fixture = FilesShareFixture()
        val front = "/data/user/0/app.receptor.broker/files/home/report.pdf"
        val other = sandboxFile.replace("offline1", "offline2")
        val io = PathIo(mapOf(front to PathKind.FILE, other to PathKind.FILE))
        assertEquals(Reason.NOT_FOUND.exit, share(fixture, io, front))
        assertEquals(Reason.NOT_FOUND.exit, share(fixture, io, other))
        assertEquals(emptyList(), fixture.links)
    }

    @Test fun aFolderInASandboxMustBeZippedBeforeSharing() {
        val fixture = FilesShareFixture()
        val io = PathIo(mapOf(sandboxFile to PathKind.FOLDER))
        assertEquals(Reason.FAILED.exit, share(fixture, io, sandboxFile))
        assertTrue(io.err.toString().contains("Zip it"))
        assertEquals(emptyList(), fixture.links)
    }

    @Test fun aReceptorCommandThatNeverAnswersIsRefusedAsUnavailableNotAsNotFound() {
        val fixture = FilesShareFixture()
        val io = PathIo(mapOf(outsideFile to PathKind.FILE), isAnswering = false)
        assertEquals(Reason.UNAVAILABLE.exit, share(fixture, io, outsideFile))
        assertEquals(
            "receptor files share: unavailable: The receptor command gave no answer about $outsideFile; this receptor binary may be out of date.\n",
            io.err.toString(),
        )
        assertEquals("", io.out.toString())
        assertEquals(emptyList(), fixture.links)
    }

    @Test fun aReceptorCommandThatNeverAnswersIsRefusedBeforeTheOwnerCanBeAsked() {
        val fixture = FilesShareFixture()
        share(fixture, PathIo(emptyMap(), isAnswering = false), outsideFile)
        assertEquals(emptyList(), fixture.tiersAsked)
    }

    @Test fun theCheckAloneRefusesAMissingPathAsBatchRunsIt() {
        val fixture = FilesShareFixture()
        val io = PathIo(emptyMap())
        val call = Call(fixture.command, Args.parse(listOf("/data/gone.txt"), fixture.command.allOptions()), fixture.caller, io, listOf("/data/gone.txt")) {}
        val failure = assertFailsWith<CommandFailure> { runBlocking { fixture.command.check(call) } }
        assertEquals(Reason.NOT_FOUND, failure.refusal)
        assertEquals(Reason.NOT_FOUND.exit, failure.code)
        assertEquals("No file or folder at /data/gone.txt.", failure.message)
        assertEquals(null, failure.hint)
        assertEquals(emptyList(), fixture.links)
    }

    @Test fun theCheckLetsAFileThroughWithoutMakingALink() {
        val fixture = FilesShareFixture()
        val io = PathIo(mapOf(outsideFile to PathKind.FILE))
        val call = Call(fixture.command, Args.parse(listOf(outsideFile), fixture.command.allOptions()), fixture.caller, io, listOf(outsideFile)) {}
        runBlocking { fixture.command.check(call) }
        assertEquals(emptyList(), fixture.links)
    }

    @Test fun anotherUsersOwnStorageCanBeSharedAndOtherUsersStorageCannot() {
        val coding = FilesShareFixture(sandbox = SandboxSlot.ONLINE1, user = 10)
        val noCode = FilesShareFixture(sandbox = null, user = 10)
        val sandbox = sandboxFile.replace("/data/user/0/", "/data/user/10/").replace(SandboxSlot.OFFLINE1.packageName, SandboxSlot.ONLINE1.packageName)
        val front = "/data/user/10/app.receptor.broker/files/agents/${noCode.caller.connectionId}/home/report.pdf"
        val io = PathIo(mapOf(sandbox to PathKind.FILE, front to PathKind.FILE, sandboxFile to PathKind.FILE))
        assertEquals(Exit.OK, share(coding, io, sandbox))
        assertEquals(Exit.OK, share(noCode, io, front))
        assertEquals(listOf(sandbox), coding.links.map { it.path })
        assertEquals("a1", coding.links.single().sandboxAssignment)
        assertEquals(listOf(Tier.READ), coding.tiersAsked)
        assertEquals(listOf(Tier.OUTBOUND), noCode.tiersAsked)
        assertEquals(Reason.NOT_FOUND.exit, share(noCode, io, front.replace("/data/user/10/", "/data/user/0/")))
    }

    @Test fun aDeviceShareUsesSendPolicyAndReturnsOnlyTheBoundLink() {
        val folder = FilesShareFixture(sandbox = SandboxSlot.ONLINE1)
        val address = FileLinkAddress.Gateway("https://relay.example", requireNotNull(GatewayRoute.parse("0".repeat(12) + "." + "1".repeat(32) + ".")))
        val final = address.origin + DeviceTransfer.PATH + "z".repeat(64)
        val seen = mutableListOf<String>()
        val revoked = mutableListOf<String>()
        val command = FilesShare(
            folders = AppFolders { "/data/user/0/$it" },
            findOwnSandbox = { SandboxAssignment(SandboxSlot.ONLINE1, 10123, "a1") },
            getAddress = { address },
            createLink = { path, assignment, ttl, once, id, _, _ ->
                Links.Link("privateToken", LinkKind.Known.SHARE, path, assignment, ttl, once, false, 0, id, 0)
            },
            proof = { DeviceTransfer.Proof.find("p".repeat(64)) },
            bind = { origin, raw, device, _ ->
                assertTrue(raw.endsWith("privateToken/report.pdf"))
                if (seen.isNotEmpty()) throw java.io.IOException("Unavailable")
                seen += device.value
                requireNotNull(DeviceTransfer.Link.find(origin, final))
            },
            revoke = { _, token -> revoked += token },
        )
        val registry = CommandRegistry({}, Gate { call ->
            assertEquals(Tier.OUTBOUND, command.tierFor(call))
            assertEquals("Shared report.pdf with tablet", command.describe(call).done)
            assertTrue(command.describe(call).fields.contains("To" to "tablet"))
            null
        }).apply { add(command) }
        val path = sandboxFile.replace("offline1", "online1")
        val io = PathIo(mapOf(path to PathKind.FILE))
        val args = listOf("files", "share", path, "--device")
        fun run(target: String) = runBlocking { registry.dispatch(args + target, folder.caller, io) }
        assertEquals(Exit.USAGE, run("all"))
        assertEquals(Exit.OK, run("tablet"))
        assertEquals(listOf("tablet"), seen)
        assertTrue(final in io.out)
        assertTrue("privateToken" !in io.out)
        assertTrue(revoked.isEmpty())
        assertEquals(Exit.UNAVAILABLE, run("tablet"))
        assertEquals(listOf("privateToken"), revoked)
    }

    @Test fun directSharesWithATargetNeverCreateAnOrdinaryLink() {
        val fixture = FilesShareFixture()
        val io = PathIo(mapOf(sandboxFile to PathKind.FILE))
        assertEquals(Exit.UNAVAILABLE, share(fixture, io, sandboxFile, "--device", "tablet"))
        assertTrue(fixture.links.isEmpty())
    }
}
