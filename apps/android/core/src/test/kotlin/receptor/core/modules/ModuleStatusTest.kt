package receptor.core.modules

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import receptor.core.modules.ModuleDeclarationFailure.Field
import receptor.core.modules.ModuleDeclarationFailure.Reason
import receptor.core.sha256
import receptor.core.toHex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ModuleStatusTest {
    private val digest = sha256("signer-1".toByteArray()).toHex()
    private val example = ModuleExample.fields
    private val screenAbility = (example.getValue("abilities") as JsonArray).single().jsonObject
    private val baseDeclaration = ModuleDeclaration.parse(ModuleExample.json)

    @Test fun unapprovedAndDisabledModulesAreOff() {
        val unapproved = ModuleEvaluation.evaluate("pkg.screen", DeclarationResult.Valid(baseDeclaration), approved = null, signersMatch = false)
        assertEquals(ModuleStatus.Off, unapproved.status)
        assertFalse(unapproved.shouldBlock)
        assertEquals(emptySet(), unapproved.effectiveInterfaces)

        val disabled = ApprovedModule.approve("pkg.screen", 1, setOf(digest), baseDeclaration).withState(ApprovedModule.State.DISABLED)
        val evaluated = ModuleEvaluation.evaluate("pkg.screen", DeclarationResult.Valid(baseDeclaration), disabled, signersMatch = true)
        assertEquals(ModuleStatus.Off, evaluated.status)
        assertEquals(emptySet(), evaluated.effectiveInterfaces)
    }

    @Test fun approvedModuleWithMatchingSignerAndSameOrNarrowerScopeIsOn() {
        val approved = ApprovedModule.approve("pkg.screen", 1, setOf(digest), declaration(listOf("screen/1", "texts/1")))
        val same = ModuleEvaluation.evaluate("pkg.screen", DeclarationResult.Valid(declaration(listOf("screen/1", "texts/1"))), approved, signersMatch = true)
        assertEquals(ModuleStatus.On, same.status)
        assertEquals(setOf(ModuleInterface.Standard.SCREEN.version, ModuleInterface.Standard.TEXTS.version), same.effectiveInterfaces)

        val narrowed = ModuleEvaluation.evaluate("pkg.screen", DeclarationResult.Valid(declaration(listOf("screen/1"))), approved, signersMatch = true)
        assertEquals(ModuleStatus.On, narrowed.status)
        assertEquals(setOf(ModuleInterface.Standard.SCREEN.version), narrowed.effectiveInterfaces)
    }

    @Test fun certificateChangeBlocksOnceAndStaysBlockedWithoutReauditing() {
        val enabled = ApprovedModule.approve("pkg.screen", 1, setOf(digest), baseDeclaration)
        val firstScan = ModuleEvaluation.evaluate("pkg.screen", DeclarationResult.Valid(baseDeclaration), enabled, signersMatch = false)
        assertEquals(ModuleStatus.Blocked, firstScan.status)
        assertTrue(firstScan.shouldBlock)
        assertEquals(emptySet(), firstScan.effectiveInterfaces)

        val alreadyBlocked = enabled.withState(ApprovedModule.State.BLOCKED)
        val secondScan = ModuleEvaluation.evaluate("pkg.screen", DeclarationResult.Valid(baseDeclaration), alreadyBlocked, signersMatch = false)
        assertEquals(ModuleStatus.Blocked, secondScan.status)
        assertFalse(secondScan.shouldBlock)
        assertEquals(emptySet(), secondScan.effectiveInterfaces)

        val originalReturned = ModuleEvaluation.evaluate("pkg.screen", DeclarationResult.Valid(baseDeclaration), alreadyBlocked, signersMatch = true)
        assertEquals(ModuleStatus.Blocked, originalReturned.status)
        assertFalse(originalReturned.shouldBlock)
    }

    @Test fun certificateChangeWithInvalidDeclarationStillBlocksAnActiveModule() {
        val enabled = ApprovedModule.approve("pkg.screen", 1, setOf(digest), baseDeclaration)
        val evaluated = ModuleEvaluation.evaluate("pkg.screen", DeclarationResult.Invalid(Field.DOCUMENT, Reason.INVALID), enabled, signersMatch = false)
        assertEquals(ModuleStatus.Blocked, evaluated.status)
        assertTrue(evaluated.shouldBlock)
    }

    @Test fun widenedDeclarationNeedsReapprovalWhileKeepingAlreadyApprovedInterfaces() {
        val approved = ApprovedModule.approve("pkg.screen", 1, setOf(digest), baseDeclaration)
        val widened = declaration(listOf("screen/1", "texts/1"))
        val evaluated = ModuleEvaluation.evaluate("pkg.screen", DeclarationResult.Valid(widened), approved, signersMatch = true)

        val status = evaluated.status as ModuleStatus.NeedsReapproval
        assertTrue(status.change.needsApproval)
        assertEquals(setOf(ModuleInterface.Standard.TEXTS.version), status.change.newInterfaces)
        assertEquals(setOf(ModuleInterface.Standard.SCREEN.version), evaluated.effectiveInterfaces)
    }

    @Test fun changedModuleIdNeedsReapprovalAndDropsAllScope() {
        val approved = ApprovedModule.approve("pkg.screen", 1, setOf(digest), baseDeclaration)
        val renamed = ModuleDeclaration.parse(JsonObject(example + ("id" to JsonPrimitive("example.other"))).toString())
        val evaluated = ModuleEvaluation.evaluate("pkg.screen", DeclarationResult.Valid(renamed), approved, signersMatch = true)

        val status = evaluated.status as ModuleStatus.NeedsReapproval
        assertTrue(status.change.hasChangedId)
        assertFalse(status.change.hasChangedSlot)
        assertEquals(emptySet(), evaluated.effectiveInterfaces)
    }

    @Test fun invalidDeclarationReportsInvalidAndGrantsNothing() {
        val evaluated = ModuleEvaluation.evaluate("pkg.bad", DeclarationResult.Invalid(Field.VERSION, Reason.UNSUPPORTED), approved = null, signersMatch = false)
        assertEquals(ModuleStatus.Invalid(Field.VERSION, Reason.UNSUPPORTED), evaluated.status)
        assertEquals(emptySet(), evaluated.effectiveInterfaces)
    }

    @Test fun parseUtf8EnforcesStrictUtf8AndByteLimitAndCombineMergesDisjointServices() {
        assertEquals(baseDeclaration.hash, ModuleDeclaration.parseUtf8(ModuleExample.json.toByteArray()).hash)

        val badUtf8 = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
        val utf8Failure = assertFailsWith<ModuleDeclarationFailure> { ModuleDeclaration.parseUtf8(badUtf8) }
        assertEquals(Field.DOCUMENT, utf8Failure.field)
        assertEquals(Reason.INVALID, utf8Failure.reason)

        val oversized = ByteArray(ModuleDeclarationLimits.MAX_BYTES + 1) { ' '.code.toByte() }
        val limitFailure = assertFailsWith<ModuleDeclarationFailure> { ModuleDeclaration.parseUtf8(oversized) }
        assertEquals(Field.DOCUMENT, limitFailure.field)
        assertEquals(Reason.LIMIT, limitFailure.reason)

        val textsAbility = JsonObject(screenAbility + mapOf("id" to JsonPrimitive("texts"), "interface" to JsonPrimitive("texts/1")))
        val textsDecl = declaration(listOf("texts/1"), listOf(textsAbility))
        val combined = ModuleDeclaration.combine(listOf(baseDeclaration, textsDecl))
        assertEquals(setOf(ModuleInterface.Standard.SCREEN.version, ModuleInterface.Standard.TEXTS.version), combined.interfaces)
        assertEquals(setOf("screen", "texts"), combined.abilities.keys)

        assertFailsWith<ModuleDeclarationFailure> { ModuleDeclaration.combine(listOf(baseDeclaration, baseDeclaration)) }
    }

    @Test fun eachServiceHasItsOwnDeclarationLimits() {
        val screenAbilities = List(ModuleDeclarationLimits.MAX_ABILITIES) { index ->
            JsonObject(screenAbility + ("id" to JsonPrimitive("screen-$index")))
        }
        val screen = declaration(listOf("screen/1"), screenAbilities)
        val textsAbility = JsonObject(screenAbility + mapOf("id" to JsonPrimitive("texts"), "interface" to JsonPrimitive("texts/1")))
        val texts = declaration(listOf("texts/1"), listOf(textsAbility))

        val combined = ModuleDeclaration.combine(listOf(screen, texts))
        val approved = ApprovedModule.approve("pkg.screen", 1, setOf(digest), combined)
        val stored = receptor.core.prefs.StoredModule.toStored(approved)

        assertEquals(screenAbilities.size + 1, combined.abilities.size)
        assertEquals(approved, receptor.core.prefs.StoredModule.parse(stored) { error(it) })
    }

    private fun declaration(interfaces: List<String>, abilities: List<JsonObject> = listOf(screenAbility)) =
        ModuleDeclaration.parse(
            JsonObject(
                example + mapOf(
                    "interfaces" to JsonArray(interfaces.map(::JsonPrimitive)),
                    "abilities" to JsonArray(abilities),
                ),
            ).toString(),
        )
}
