package receptor.core.modules

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import receptor.core.modules.ModuleDeclarationFailure.Field
import receptor.core.modules.ModuleDeclarationFailure.Reason
import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ModuleDeclarationTest {
    private val example = ModuleExample.fields
    private val screen = example.getValue("abilities").let { (it as JsonArray).single() as JsonObject }

    @Test fun thePublishedExampleParses() {
        val parsed = ModuleDeclaration.parse(ModuleExample.json)

        assertEquals("example.screen", parsed.id)
        assertEquals(setOf(ModuleInterface.Standard.SCREEN.version), parsed.interfaces)
        assertEquals(
            ModuleAbility("screen", "Screen", "Read the current app and act on its screen.", ModuleInterface.Standard.SCREEN.version, ModuleAbility.Tier.ACT),
            parsed.abilities.getValue("screen"),
        )
        assertNull(parsed.slot)
    }

    @Test fun malformedDocumentsGetATypedFailure() {
        val malformed = listOf(
            "", "[]", "null", "{", "{version:1}",
            """{"x":tru}""", """{"x":01}""", """{"x":true,}""", """{"x":[1,]}""",
            """{"x":1 "y":2}""", """{"x":"\v"}""",
            """{"x":"a""b"}""", """{"x":[true false]}""",
        )
        malformed.forEach { assertRefused(it, Field.DOCUMENT, Reason.INVALID) }
        assertRefused("{}", Field.VERSION, Reason.MISSING)
        assertRefused("""{"version":1,"version":1}""", Field.DOCUMENT, Reason.DUPLICATE)
        assertRefused("""{"x":{"a":1,"\u0061":2}}""", Field.DOCUMENT, Reason.DUPLICATE)
    }

    @Test fun eachRequiredFieldMustBePresent() {
        for (field in listOf(Field.VERSION, Field.ID, Field.INTERFACES, Field.ABILITIES)) {
            assertRefused(JsonObject(example - field.key).toString(), field, Reason.MISSING)
        }
        for (field in listOf(Field.ID, Field.TITLE, Field.DESCRIPTION, Field.INTERFACE, Field.TIER)) {
            assertRefused(withAbilities(JsonObject(screen - field.key)), field, Reason.MISSING)
        }
    }

    @Test fun declarationFieldsRequireTheContractTypesAndValues() {
        val invalid = listOf(
            Triple(Field.VERSION, JsonPrimitive("1"), Reason.INVALID),
            Triple(Field.VERSION, JsonPrimitive(1.0), Reason.INVALID),
            Triple(Field.VERSION, JsonPrimitive(0), Reason.INVALID),
            Triple(Field.VERSION, JsonPrimitive(2), Reason.UNSUPPORTED),
            Triple(Field.ID, JsonPrimitive(1), Reason.INVALID),
            Triple(Field.ID, JsonPrimitive("Screen.Example"), Reason.INVALID),
            Triple(Field.ID, JsonPrimitive("screen"), Reason.INVALID),
            Triple(Field.ID, JsonPrimitive("screen..example"), Reason.INVALID),
            Triple(Field.INTERFACES, JsonPrimitive("screen/1"), Reason.INVALID),
            Triple(Field.INTERFACES, JsonArray(emptyList()), Reason.INVALID),
            Triple(Field.INTERFACES, JsonArray(listOf(JsonNull)), Reason.INVALID),
            Triple(Field.INTERFACES, strings("screen/0"), Reason.INVALID),
            Triple(Field.INTERFACES, strings("screen/01"), Reason.INVALID),
            Triple(Field.INTERFACES, strings("Screen/1"), Reason.INVALID),
            Triple(Field.INTERFACES, strings("screen/2147483648"), Reason.LIMIT),
            Triple(Field.INTERFACES, strings("screen/1", "screen/1"), Reason.DUPLICATE),
            Triple(Field.ABILITIES, JsonObject(emptyMap()), Reason.INVALID),
            Triple(Field.ABILITIES, strings("screen"), Reason.INVALID),
            Triple(Field.ABILITIES, JsonArray(listOf(screen, screen)), Reason.DUPLICATE),
            Triple(Field.SLOT, JsonNull, Reason.INVALID),
            Triple(Field.SLOT, JsonPrimitive("offline1"), Reason.INVALID),
        )
        for ((field, value, reason) in invalid) assertRefused(withField(field, value), field, reason)
    }

    @Test fun eachAbilityFieldIsValidated() {
        val invalid = listOf(
            Field.ID to JsonNull,
            Field.ID to JsonPrimitive("bad--id"),
            Field.TITLE to JsonPrimitive(true),
            Field.TITLE to JsonPrimitive(" "),
            Field.TITLE to JsonPrimitive("bad\nline"),
            Field.DESCRIPTION to JsonNull,
            Field.DESCRIPTION to JsonPrimitive("one\u2028two"),
            Field.INTERFACE to JsonPrimitive("texts/1"),
            Field.INTERFACE to JsonPrimitive("screen/2"),
            Field.TIER to JsonPrimitive("READ"),
            Field.TIER to JsonPrimitive(2),
        )
        for ((field, value) in invalid) {
            assertRefused(withAbilities(JsonObject(screen + (field.key to value))), field, Reason.INVALID)
        }
    }

    @Test fun requiresIsAnOptionalListOfInterfaceKeys() {
        assertEquals(emptySet(), ModuleDeclaration.parse(ModuleExample.json).requires)
        assertEquals(emptySet(), ModuleDeclaration.parse(withField(Field.REQUIRES, strings())).requires)
        assertEquals(
            setOf(ModuleInterface.Standard.TEXTS.version, ModuleInterface("custom", 2)),
            ModuleDeclaration.parse(withField(Field.REQUIRES, strings("texts/1", "custom/2"))).requires,
        )
        val most = List(ModuleDeclarationLimits.MAX_REQUIRES) { "texts/${it + 1}" }
        assertEquals(ModuleDeclarationLimits.MAX_REQUIRES, ModuleDeclaration.parse(withField(Field.REQUIRES, strings(*most.toTypedArray()))).requires.size)
    }

    @Test fun requiresIsValidatedLikeInterfaces() {
        val tooMany = List(ModuleDeclarationLimits.MAX_REQUIRES + 1) { "texts/${it + 1}" }
        val invalid = listOf(
            JsonNull to Reason.INVALID,
            JsonPrimitive("texts/1") to Reason.INVALID,
            JsonArray(listOf(JsonNull)) to Reason.INVALID,
            strings("texts/0") to Reason.INVALID,
            strings("Texts/1") to Reason.INVALID,
            strings("texts/2147483648") to Reason.LIMIT,
            strings("x".repeat(ModuleDeclarationLimits.MAX_INTERFACE_KEY_CHARS) + "/1") to Reason.LIMIT,
            strings(*tooMany.toTypedArray()) to Reason.LIMIT,
            strings("texts/1", "texts/1") to Reason.DUPLICATE,
            strings("screen/1") to Reason.INVALID,
        )
        for ((value, reason) in invalid) assertRefused(withField(Field.REQUIRES, value), Field.REQUIRES, reason)
    }

    @Test fun combinedDeclarationsUnionRequirementsAndRefuseOneTheyServeThemselves() {
        val screen = ModuleDeclaration.parse(withField(Field.REQUIRES, strings("code/1")))
        val texts = ModuleDeclaration.parse(
            """{"version":1,"id":"example.screen","interfaces":["texts/1"],"abilities":[],"requires":["code/1"]}""",
        )
        assertEquals(setOf(ModuleInterface.Standard.CODE.version), ModuleDeclaration.combine(listOf(screen, texts)).requires)

        val needsScreen = ModuleDeclaration.parse(
            """{"version":1,"id":"example.screen","interfaces":["texts/1"],"abilities":[],"requires":["screen/1"]}""",
        )
        val failure = assertFailsWith<ModuleDeclarationFailure> {
            ModuleDeclaration.combine(listOf(ModuleDeclaration.parse(ModuleExample.json), needsScreen))
        }
        assertEquals(Field.REQUIRES, failure.field)
        assertEquals(Reason.INVALID, failure.reason)
    }

    @Test fun codeSlotUsesTheSandboxRegistry() {
        val code = JsonObject(example + mapOf("interfaces" to strings("code/1"), "abilities" to JsonArray(emptyList())))
        for (slot in SandboxSlot.entries) {
            assertEquals(slot, ModuleDeclaration.parse(JsonObject(code + ("slot" to JsonPrimitive(slot.key))).toString()).slot)
        }
        assertRefused(JsonObject(code + ("slot" to JsonPrimitive("online9"))).toString(), Field.SLOT, Reason.INVALID)
    }

    @Test fun declarationCapsIncludeUnknownFieldsAndCountUtf8Bytes() {
        val payload = ModuleExample.json.trim()
        val start = payload.dropLast(1) + ""","future":""" + "\""
        val end = "\"}"
        val fillerLength = ModuleDeclarationLimits.MAX_BYTES - start.toByteArray().size - end.length
        val full = start + "é".repeat(fillerLength / 2) + "x".repeat(fillerLength % 2) + end
        assertEquals(ModuleDeclarationLimits.MAX_BYTES, full.toByteArray().size)
        assertEquals(ModuleDeclaration.parse(payload).hash, ModuleDeclaration.parse(full).hash)
        assertRefused(full + " ", Field.DOCUMENT, Reason.LIMIT)

        fun withDepth(depth: Int) = payload.dropLast(1) + ""","future":""" + "[".repeat(depth) + "0" + "]".repeat(depth) + "}"
        ModuleDeclaration.parse(withDepth(ModuleDeclarationLimits.MAX_DEPTH - 1))
        assertRefused(withDepth(ModuleDeclarationLimits.MAX_DEPTH), Field.DOCUMENT, Reason.LIMIT)
    }

    @Test fun parsedFieldsRespectTheirCapsAtTheBoundary() {
        val maxId = "e." + "a".repeat(ModuleDeclarationLimits.MAX_ID_CHARS - 2)
        val maxInterface = "a".repeat(ModuleDeclarationLimits.MAX_INTERFACE_KEY_CHARS - 2) + "/1"
        val maxInterfaces = List(ModuleDeclarationLimits.MAX_INTERFACES) { "screen/${it + 1}" }
        val maxAbilities = List(ModuleDeclarationLimits.MAX_ABILITIES) { JsonObject(screen + ("id" to JsonPrimitive("ability-$it"))) }
        val accepted = listOf(
            withField(Field.ID, JsonPrimitive(maxId)),
            withField(Field.INTERFACES, strings(*maxInterfaces.toTypedArray())),
            withField(Field.INTERFACES, strings("screen/1", maxInterface, "future.api/${Int.MAX_VALUE}")),
            withAbilities(*maxAbilities.toTypedArray()),
        )
        accepted.forEach(ModuleDeclaration::parse)
        assertRefused(withField(Field.ID, JsonPrimitive(maxId + "x")), Field.ID, Reason.LIMIT)
        assertRefused(withField(Field.INTERFACES, strings("x$maxInterface")), Field.INTERFACES, Reason.LIMIT)
        assertRefused(withField(Field.INTERFACES, strings(*(maxInterfaces + "future/1").toTypedArray())), Field.INTERFACES, Reason.LIMIT)
        assertRefused(withAbilities(*(maxAbilities + screen).toTypedArray()), Field.ABILITIES, Reason.LIMIT)

        for ((field, char, cap) in listOf(
            Triple(Field.ID, "x", ModuleDeclarationLimits.MAX_ABILITY_ID_CHARS),
            Triple(Field.TITLE, "📱", ModuleDeclarationLimits.MAX_TITLE_CODE_POINTS),
            Triple(Field.DESCRIPTION, "📱", ModuleDeclarationLimits.MAX_DESCRIPTION_CODE_POINTS),
        )) {
            ModuleDeclaration.parse(withAbilities(JsonObject(screen + (field.key to JsonPrimitive(char.repeat(cap))))))
            assertRefused(withAbilities(JsonObject(screen + (field.key to JsonPrimitive(char.repeat(cap + 1))))), field, Reason.LIMIT)
        }
        val tooLongTarget = JsonObject(screen + ("interface" to JsonPrimitive("x$maxInterface")))
        assertRefused(withAbilities(tooLongTarget), Field.INTERFACE, Reason.LIMIT)
    }

    private fun withField(field: Field, value: JsonElement) = JsonObject(example + (field.key to value)).toString()
    private fun withAbilities(vararg abilities: JsonObject) = withField(Field.ABILITIES, JsonArray(abilities.toList()))
    private fun strings(vararg entry: String) = JsonArray(entry.map(::JsonPrimitive))

    private fun assertRefused(json: String, field: Field, reason: Reason) {
        val failure = assertFailsWith<ModuleDeclarationFailure> { ModuleDeclaration.parse(json) }
        assertEquals(field, failure.field, json.take(200))
        assertEquals(reason, failure.reason, json.take(200))
    }
}
