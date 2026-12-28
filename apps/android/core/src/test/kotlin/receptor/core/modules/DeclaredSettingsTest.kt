package receptor.core.modules

import receptor.core.policy.RiskyAbilityId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DeclaredSettingsTest {
    private val toggle = """{"id":"settings","interface":"screen/1","title":"Settings","description":"Tap in Settings.","level":"severe"}"""
    private val grant = """{"id":"code","interface":"code/1","title":"Code","description":"Run code.","choices":[{"id":"none","title":"Off"},{"id":"offline","title":"Offline"},{"id":"online","title":"Online"}]}"""

    private fun parse(fields: String, target: String = "screen/1") = ModuleDeclaration.parse(
        """{"version":1,"id":"example.module","interfaces":["$target"],"abilities":[],$fields}""",
    )

    @Test fun guideContentChangesKeepApprovalButSwitchAndTopicChangesDoNot() {
        val digest = "a".repeat(64)
        val guide = """{"topic":"screen","interface":"screen/1","digest":"sha256:$digest","size":12}"""
        val fields = """"switches":[$toggle],"guides":[$guide]"""
        val original = parse(fields)
        val record = ApprovedModule.approve("example.module", 1L, setOf("a".repeat(64)), original)
        for (edit in listOf(fields.replace("12", "14"), fields.replace(digest, "b".repeat(64)))) {
            val revised = parse(edit)
            assertNotEquals(original, revised)
            assertFalse(ModuleChange.compare(original, revised).needsApproval)
            assertFalse(ModuleChange.compare(record, revised).needsApproval)
            val expanded = ModuleDeclaration.parse(
                """{"version":1,"id":"example.module","interfaces":["screen/1","screen/2"],"abilities":[],$edit}""",
            )
            assertTrue(ModuleChange.compare(record, expanded).needsApproval)
            assertTrue(ModuleChange.compare(record, parse(edit.replace("Tap in", "Open"))).needsApproval)
            assertTrue(ModuleChange.compare(record, parse(edit.replace("\"screen\"", "\"other\""))).needsApproval)
        }
    }

    @Test fun changingAGrantAlongsideGuideContentStillNeedsApproval() {
        val digest = "a".repeat(64)
        val guide = """{"topic":"code","interface":"code/1","digest":"sha256:$digest","size":12}"""
        val fields = """"grants":[$grant],"guides":[$guide]"""
        val original = parse(fields, "code/1")
        val revised = fields.replace("12", "14").replace("Run code.", "Run scripts.")
        assertTrue(ModuleChange.compare(original, parse(revised, "code/1")).needsApproval)
    }

    @Test fun emptySettingsKeepTheOldApprovalHash() {
        val old = ModuleDeclaration.parse(ModuleExample.json)
        val empty = ModuleDeclaration.parse(ModuleExample.json.trimEnd().dropLast(1) + ""","switches":[],"grants":[]}""")
        assertTrue(old.settings.isEmpty)
        assertEquals(old.hash, empty.hash)
        assertFalse(ModuleChange.compare(old, empty).needsApproval)
    }

    @Test fun aNewSettingOrChangedLabelNeedsApproval() {
        val old = parse(""""switches":[]""")
        val fields = """"switches":[$toggle],"settingsActivity":"example.module.Settings""""
        val proposed = parse(fields)
        assertEquals(RiskyAbilityId.SETTINGS, proposed.settings.switches.single().ability)
        assertEquals("example.module.Settings", proposed.settings.activity)
        assertNotEquals(old.hash, proposed.hash)
        assertTrue(ModuleChange.compare(old, proposed).needsApproval)
        val record = ApprovedModule.approve("example.module", 1L, setOf("a".repeat(64)), proposed)
        assertFalse(ModuleChange.compare(record, proposed).needsApproval)
        assertTrue(ModuleChange.compare(record, parse(fields.replace("Tap in", "Open"))).needsSettingsReview)
    }

    @Test fun aChangeOfWordsAloneIsToldApartFromAChangeOfScope() {
        val fields = """"switches":[$toggle]"""
        val record = ApprovedModule.approve("example.module", 1L, setOf("a".repeat(64)), parse(fields))
        val reworded = parse(fields.replace("Tap in", "Open"))
        assertTrue(ModuleChange.compare(record, reworded).hasOnlyChangedText)
        assertFalse(ModuleChange.compare(record, parse(fields)).hasOnlyChangedText)
        val access = ModuleAndroidAccess(permissions = listOf("android.permission.CAMERA"))
        assertFalse(ModuleChange.compare(record, reworded, access).hasOnlyChangedText)
    }

    @Test fun rejectsOtherProvidersBaseSwitchesDuplicatesAndMisleadingLabels() {
        for (item in listOf(
            toggle.replace("screen/1", "screen.pin/1"), toggle.replace("settings", "camera"),
            toggle.replace("severe", "raised"), toggle.replace("Tap", "\\u202eTap"), "$toggle,$toggle",
        )) assertFailsWith<ModuleDeclarationFailure> { parse(""""switches":[$item]""") }
        assertFailsWith<ModuleDeclarationFailure> { parse(""""settingsActivity":"example/.Settings"""") }
    }

    @Test fun onlyCodeCanDeclareItsExactGrantOrder() {
        val fields = """"grants":[$grant]"""
        assertEquals(listOf("none", "offline", "online"), parse(fields, "code/1").settings.grants.single().choices.map { it.id })
        assertFailsWith<ModuleDeclarationFailure> { parse(fields) }
        assertFailsWith<ModuleDeclarationFailure> { parse(fields.replace("offline", "online"), "code/1") }
        assertFailsWith<ModuleDeclarationFailure> { parse("""$fields,"slot":"offline1"""", "code/1") }
    }
}
