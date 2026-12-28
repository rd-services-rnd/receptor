package receptor.core.modules

import receptor.core.prefs.StoredModule
import receptor.core.sha256
import receptor.core.toHex
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ApprovedModuleTest {
    private val digestA = sha256("cert-a".toByteArray()).toHex()
    private val digestB = sha256("cert-b".toByteArray()).toHex()
    private val declaration = ModuleDeclaration.parse(ModuleExample.json)

    @Test fun approvingADeclarationPinsPackageSignersHashInterfacesAndAbilities() {
        val approved = ApprovedModule.approve("app.receptor.module.screen", 1, setOf(digestA), declaration)

        assertEquals("app.receptor.module.screen", approved.packageName)
        assertEquals(1L, approved.installedAtMs)
        assertEquals("example.screen", approved.moduleId)
        assertEquals(setOf(digestA), approved.signerDigests)
        assertEquals(declaration.hash, approved.declarationHash)
        assertEquals(declaration.interfaces, approved.interfaces)
        assertEquals(
            mapOf("screen" to ApprovedAbility("screen", ModuleInterface.Standard.SCREEN.version, ModuleAbility.Tier.ACT)),
            approved.abilities,
        )
        assertEquals(ApprovedModule.State.ENABLED, approved.state)
        assertTrue(approved.isEnabled)
    }

    @Test fun approvedRequirementsAreStoredAndARowWithoutThemReadsAsNone() {
        val needy = ModuleDeclaration.parse(ModuleExample.json.trim().dropLast(1) + ""","requires":["texts/1","code/1"]}""")
        val approved = ApprovedModule.approve("app.receptor.module.screen", 1, setOf(digestA), needy)
        assertEquals(needy.requires, approved.requires)
        val failures = mutableListOf<String>()
        val stored = StoredModule.toStored(approved)
        assertTrue("\"requires\":[\"code/1\",\"texts/1\"]" in stored, stored)
        assertEquals(approved, StoredModule.parse(stored, failures::add))

        val bare = stored.replace(",\"requires\":[\"code/1\",\"texts/1\"]", "")
        assertFalse("requires" in bare, bare)
        assertEquals(emptySet(), StoredModule.parse(bare, failures::add)?.requires)
        assertEquals(emptyList(), failures)

        for (requires in listOf("\"bad\"", "\"texts/1\",\"texts/1\"", "\"screen/1\"")) {
            val row = stored.replace("\"code/1\",\"texts/1\"", requires)
            assertNull(StoredModule.parse(row, failures::add), row)
        }
        assertEquals(3, failures.size)
    }

    @Test fun storedModuleRoundTripsAndRejectsInvalidInput() {
        val approved = ApprovedModule.approve("app.receptor.module.screen", 1, setOf(digestA, digestB), declaration)
        val failures = mutableListOf<String>()

        val stored = StoredModule.toStored(approved)
        assertEquals(approved, StoredModule.parse(stored, failures::add))
        assertEquals(emptyList(), failures)

        val disabled = approved.withState(ApprovedModule.State.DISABLED)
        assertEquals(disabled, StoredModule.parse(StoredModule.toStored(disabled), failures::add))

        assertNull(StoredModule.parse(null, failures::add))
        assertEquals(emptyList(), failures)

        val invalidRows = listOf(
            "",
            "{}",
            stored.replace("app.receptor.module.screen", "wrong/package"),
            stored.replace(digestB, digestA),
            stored.replace("\"installedAtMs\":1", "\"installedAtMs\":0"),
            stored.replace(digestA, "not-a-digest"),
            stored.replace("\"enabled\"", "\"unknown\""),
            stored.replace("\"screen/1\"", "\"bad\""),
        )
        for (row in invalidRows) {
            assertNull(StoredModule.parse(row, failures::add), row)
        }
        assertEquals(invalidRows.size, failures.size)
    }

    @Test fun storedSlotRoundTripsAndARowWithoutASlotIsReadable() {
        val slotDeclaration = ModuleDeclaration.parse(
            """{"version":1,"id":"app.receptor.module.code","interfaces":["code/1"],"slot":"offline1","abilities":[]}""",
        )
        val approved = ApprovedModule.approve("app.receptor.sandbox.offline1", 1, setOf(digestA), slotDeclaration)
        val failures = mutableListOf<String>()

        val stored = StoredModule.toStored(approved)
        assertTrue("\"slot\":\"offline1\"" in stored, stored)
        assertEquals(approved, StoredModule.parse(stored, failures::add))

        val withoutSlot = stored.replace(",\"slot\":\"offline1\"", "")
        assertFalse("\"slot\"" in withoutSlot, withoutSlot)
        val slotless = StoredModule.parse(withoutSlot, failures::add)
        assertEquals(null, slotless?.slot)
        assertEquals(approved.copy(slot = null), slotless)
        assertEquals(emptyList(), failures)

        val unknownSlot = stored.replace("\"offline1\"", "\"offline9\"")
        assertNull(StoredModule.parse(unknownSlot, failures::add))
        val slotWithoutCode = stored.replace("\"code/1\"", "\"screen/1\"")
        assertNull(StoredModule.parse(slotWithoutCode, failures::add))
        assertEquals(2, failures.size)
    }

    @Test fun certificateDigestParsesShortensAndChecksExactCurrentSignerSet() {
        val bytes = sha256("cert-a".toByteArray())
        val hex = bytes.toHex()
        assertContentEquals(bytes, CertificateDigest.parseHex(hex))
        assertEquals(
            "${hex.uppercase().substring(0, 4)}:${hex.uppercase().substring(4, 8)} … ${hex.uppercase().substring(56, 60)}:${hex.uppercase().substring(60, 64)}",
            CertificateDigest.shorten(hex),
        )

        assertTrue(CertificateDigest.matchesPinnedSigners(setOf(digestA), setOf(digestA)) { it.contentEquals(bytes) })
        assertFalse(CertificateDigest.matchesPinnedSigners(setOf(digestA), setOf(digestB)) { true })
        assertFalse(CertificateDigest.matchesPinnedSigners(setOf(digestA), setOf(digestA)) { false })
        assertFalse(CertificateDigest.matchesPinnedSigners(emptySet(), emptySet()) { true })
    }
}
