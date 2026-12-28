package receptor.core.cli

import kotlinx.coroutines.test.runTest
import receptor.core.Clock
import receptor.core.Exit
import receptor.core.files.AppFolders
import receptor.core.sandbox.SandboxSlot
import receptor.core.policy.AgentMode
import receptor.core.policy.Answer
import receptor.core.policy.CodeAccess
import receptor.core.policy.Policy
import receptor.core.policy.RequestKind
import receptor.core.policy.Taint
import receptor.core.policy.Sessions
import receptor.core.policy.Settings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FileLinkTierTest {
    private val folders = AppFolders { "/data/user/0/$it" }
    private val ownHome = "/data/user/0/app.receptor.broker/files/agents/owner/home/report.pdf"
    private val otherHome = ownHome.replace("/owner/", "/other/")
    private val shared = "/sdcard/Download/report.pdf"

    @Test fun anAgentWithoutCodeReceivesInItsOwnHomeAtTheReadTierButSharesFromItAsASend() {
        assertEquals(Tier.OUTBOUND, FileLinkTier.forShare(folders, ownHome, "owner", null))
        assertEquals(Tier.READ, FileLinkTier.forReceive(folders, ownHome, "owner", null))
        for (path in listOf(otherHome, shared)) {
            assertEquals(Tier.OUTBOUND, FileLinkTier.forShare(folders, path, "owner", null))
            assertEquals(Tier.ACT, FileLinkTier.forReceive(folders, path, "owner", null))
        }
    }

    @Test fun anAgentWithOfflineCodeReceivesInItsOwnSandboxAtTheReadTierButSharesFromItAsASend() {
        val sandbox = "/data/user/0/app.receptor.sandbox.offline1/files/home/report.pdf"
        assertEquals(Tier.OUTBOUND, FileLinkTier.forShare(folders, sandbox, "owner", SandboxSlot.OFFLINE1))
        assertEquals(Tier.READ, FileLinkTier.forReceive(folders, sandbox, "owner", SandboxSlot.OFFLINE1))
        assertEquals(Tier.OUTBOUND, FileLinkTier.forShare(folders, ownHome, "owner", SandboxSlot.OFFLINE1))
        assertEquals(Tier.ACT, FileLinkTier.forReceive(folders, shared, "owner", SandboxSlot.OFFLINE1))
    }

    @Test fun anAgentWithOnlineCodeSharesFromItsOwnSandboxAtTheReadTierOnly() {
        val sandbox = "/data/user/0/app.receptor.sandbox.online1/files/home/report.pdf"
        assertEquals(Tier.READ, FileLinkTier.forShare(folders, sandbox, "owner", SandboxSlot.ONLINE1))
        assertEquals(Tier.READ, FileLinkTier.forReceive(folders, sandbox, "owner", SandboxSlot.ONLINE1))
        assertEquals(Tier.OUTBOUND, FileLinkTier.forShare(folders, sandbox.replace("online1", "online2"), "owner", SandboxSlot.ONLINE1))
        assertEquals(Tier.OUTBOUND, FileLinkTier.forShare(folders, ownHome, "owner", SandboxSlot.ONLINE1))
        assertEquals(Tier.OUTBOUND, FileLinkTier.forShare(folders, shared, "owner", SandboxSlot.ONLINE1))
    }

    private data class ShareOutcome(val tier: Tier, val exit: Int, val asked: List<RequestKind>)

    private suspend fun shareOwnFile(mode: AgentMode, isTainted: Boolean = false): ShareOutcome {
        val slot = when (mode.settings.code) {
            CodeAccess.NONE -> null
            CodeAccess.OFFLINE -> SandboxSlot.OFFLINE1
            CodeAccess.ONLINE -> SandboxSlot.ONLINE1
        }
        val path = slot?.let { "/data/user/0/app.receptor.sandbox.${it.key}/files/home/report.pdf" } ?: ownHome
        val asked = mutableListOf<RequestKind>()
        val tiers = mutableListOf<Tier>()
        val share = object : Command() {
            override val name = "files share"
            override val summary = ""
            override val tier = Tier.READ
            override fun tierFor(call: Call) = FileLinkTier.forShare(folders, path, call.caller.connectionId, slot).also { tiers += it }
            override fun outbound(call: Call) = Outbound.SHARES
            override suspend fun run(call: Call): Int = Exit.OK
        }
        val settings = object : Settings {
            override fun findAgent(connectionId: String) = mode.settings
            override fun isAgentPaused(connectionId: String) = false
        }
        val sessions = Sessions(Clock { 0 })
        if (isTainted) sessions.mark("owner", Taint.Read("a text", 0))
        val policy = Policy({ asked += it.kind; Answer.APPROVED }, sessions, settings, Clock { 0 })
        val registry = CommandRegistry({}, policy).apply { add(share) }
        val exit = registry.dispatch(listOf("files", "share"), Caller("owner", "Claude", "g"), FakeIo())
        return ShareOutcome(tiers.first(), exit, asked)
    }

    @Test fun sharingFromItsOwnStorageFollowsEachModeUnlessItsCodeIsOnline() = runTest {
        assertEquals(ShareOutcome(Tier.OUTBOUND, Exit.OK, listOf(RequestKind.STEP)), shareOwnFile(AgentMode.ASK_ME_FIRST))
        assertEquals(ShareOutcome(Tier.OUTBOUND, Exit.DENIED, emptyList()), shareOwnFile(AgentMode.READ_ONLY))
        assertEquals(ShareOutcome(Tier.OUTBOUND, Exit.OK, listOf(RequestKind.OUTBOUND)), shareOwnFile(AgentMode.CAREFUL))
        assertEquals(ShareOutcome(Tier.OUTBOUND, Exit.OK, emptyList()), shareOwnFile(AgentMode.TRUSTED))
        assertEquals(ShareOutcome(Tier.OUTBOUND, Exit.OK, listOf(RequestKind.OUTBOUND)), shareOwnFile(AgentMode.TRUSTED, isTainted = true))
        assertEquals(ShareOutcome(Tier.OUTBOUND, Exit.OK, emptyList()), shareOwnFile(AgentMode.AUTOPILOT, isTainted = true))
        assertEquals(ShareOutcome(Tier.READ, Exit.OK, emptyList()), shareOwnFile(AgentMode.FULL_ACCESS, isTainted = true))
    }

    @Test fun aReadOnlyAgentIsRefusedFilesReceiveOutsideItsHome() = runTest {
        var ran = false
        val receive = object : Command() {
            override val name = "files receive"
            override val summary = ""
            override val tier = Tier.READ
            override fun tierFor(call: Call) = FileLinkTier.forReceive(folders, shared, call.caller.connectionId, null)
            override suspend fun run(call: Call): Int { ran = true; return Exit.OK }
        }
        val readOnly = object : Settings {
            override fun findAgent(connectionId: String) = AgentMode.READ_ONLY.settings
            override fun isAgentPaused(connectionId: String) = false
        }
        val policy = Policy({ Answer.APPROVED }, Sessions(Clock { 0 }), readOnly, Clock { 0 })
        val registry = CommandRegistry({}, policy).apply { add(receive) }
        val io = FakeIo()

        val exit = registry.dispatch(listOf("files", "receive"), Caller("c1", "Claude", "g"), io)

        assertEquals(Exit.DENIED, exit)
        assertTrue(io.err.contains("read-only"), io.err.toString())
        assertEquals(false, ran)
    }

    @Test fun anotherUsersOwnStorageIsStillTheAgentsOwn() {
        val user10 = AppFolders { "/data/user/10/$it" }
        val front = "/data/user/10/app.receptor.broker/files/agents/owner/home/report.pdf"
        val sandbox = "/data/user/10/app.receptor.sandbox.online1/files/home/report.pdf"
        assertEquals(Tier.READ, FileLinkTier.forReceive(user10, front, "owner", null))
        assertEquals(Tier.READ, FileLinkTier.forShare(user10, sandbox, "owner", SandboxSlot.ONLINE1))
        assertEquals(Tier.ACT, FileLinkTier.forReceive(user10, front.replace("/10/", "/0/"), "owner", null))
    }
}
