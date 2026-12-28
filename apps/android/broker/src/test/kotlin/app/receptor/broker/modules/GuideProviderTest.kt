package app.receptor.broker.modules

import app.receptor.broker.modules.ReviewedGuide
import kotlinx.coroutines.runBlocking
import receptor.core.skills.Guide
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class GuideProviderTest : ModuleTestBase() {
    private val guide = ReviewedGuide.SCREEN
    private val root = File("../modules/screen/src/main")
    private val document = root.resolve("res/raw/module.json").readText()
    private val bytes = root.resolve("assets/" + Guide.asset(guide.topic)).readBytes()

    @Test fun anUnchangedApprovedInstallationKeepsAccessWhenItsGuideIsUpdated() = runBlocking<Unit> {
        val pkg = guide.provider
        packages.add(pkg, document, className = "Service")
        approve(pkg)
        val original = requireNotNull(modules.listInstalled().single().candidate.parsed)
        records.save(requireNotNull(records.find(pkg)).copy(declarationHash = original.hash))
        modules.rescan()
        assertEquals(original.approvalHash, records.find(pkg)?.declarationHash)
        packages.info[pkg] = packages.info.getValue(pkg).copy(updatedAtMs = 2)
        val updated = bytes + 10.toByte()
        val revised = Guide.parse(guide.topic, updated)
        val old = original.guides.single()
        packages.contents[pkg to RESOURCE_ID] = document.replace(old.digest, revised.digest)
            .replace(old.size.toString(), updated.size.toString()).toByteArray()
        modules.rescan()
        assertEquals(revised.text, guide.findVerified(modules, { true }) { updated }?.text)
        assertNull(guide.findVerified(modules, { true }) { bytes })
    }

    @Test fun aProviderMustStayApprovedAndUnchangedThroughTheRead() = runBlocking<Unit> {
        val pkg = guide.provider
        packages.add(pkg, document, className = "Service")
        modules.rescan()
        assertNull(guide.findVerified(modules, { true }) { error("Unapproved") })
        approve(pkg)
        assertNull(guide.findVerified(modules, { false }) { error("Wrong signer") })
        assertEquals(bytes.decodeToString(), guide.findVerified(modules, { true }) {
            assertEquals(bytes.size + 1, it)
            bytes
        }?.text)
        assertNull(guide.findVerified(modules, { true }) { bytes + 10.toByte() })
        assertNull(guide.findVerified(modules, { true }) {
            packages.changeSigners(pkg, setOf(REPLACEMENT))
            bytes
        })
    }

    @Test fun approvingAnotherPackageDoesNotAuthoriseItsGuide() = runBlocking<Unit> {
        packages.add(SCREEN, document, className = "Service")
        approve(SCREEN)
        assertNull(guide.findVerified(modules, { true }) { error("Unexpected package") })
    }
}
