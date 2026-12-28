package receptor.conventions

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlatformReasonConventionTest {
    private class Entry(private val json: JsonObject) {
        val name = getText("name")
        val platforms = json.getValue("platforms").jsonArray.map { it.jsonPrimitive.content }.toSet() intersect PHONES
        val flags = json["flags"]?.jsonObject?.keys.orEmpty()
        val hasReason = json["onlyBecause"]?.jsonPrimitive?.content?.isNotBlank() == true
        val explainedFlags = json[FLAG_REASONS]?.jsonObject?.filterValues { it.jsonPrimitive.content.isNotBlank() }?.keys.orEmpty()

        val outputFields = json["outputFields"]?.jsonArray?.map { it.jsonPrimitive.content }?.toSet()
        val explainedFields = json[FIELD_REASONS]?.jsonObject?.filterValues { it.jsonPrimitive.content.isNotBlank() }?.keys.orEmpty()

        private fun getText(key: String) = json.getValue(key).jsonPrimitive.content
    }

    private fun listProblems(entries: List<Entry>): List<String> = entries.filter { it.platforms.isNotEmpty() }.groupBy { it.name }.flatMap { (name, own) ->
        val isOnBoth = own.flatMap { it.platforms }.toSet() == PHONES
        val oneSided = if (own.size < 2) emptySet() else own.flatMap { it.flags }.toSet() - own.map { it.flags }.reduce(Set<String>::intersect)
        val explained = own.flatMap { it.explainedFlags intersect it.flags }.toSet()
        val stale = own.flatMap { it.explainedFlags - (it.flags intersect oneSided) }
        listOfNotNull(
            "$name is on one phone only: add onlyBecause".takeIf { !isOnBoth && own.none { it.hasReason } },
            "$name is on both phones: remove onlyBecause".takeIf { isOnBoth && own.any { it.hasReason } },
        ) + (oneSided - explained).map { "$name --$it is on one phone only: add it to $FLAG_REASONS" } +
            stale.map { "$name gives a reason for --$it, which isn't only on that phone: remove it from $FLAG_REASONS" } + listFieldProblems(name, own)
    }

    private fun listFieldProblems(name: String, own: List<Entry>): List<String> {
        val answers = own.mapNotNull { it.outputFields }
        val all = answers.flatten().toSet()
        val oneSided = if (answers.size < 2) emptySet() else all - answers.reduce(Set<String>::intersect)
        val explained = own.flatMap { it.explainedFields intersect it.outputFields.orEmpty() }.toSet()
        val explainable = if (answers.size < 2) all else oneSided
        val stale = own.flatMap { it.explainedFields - (it.outputFields.orEmpty() intersect explainable) }
        return (oneSided - explained).map { "$name answers with $it on one phone only: add it to $FIELD_REASONS" } +
            stale.map { "$name gives a reason for $it, which isn't only on that phone: remove it from $FIELD_REASONS" }
    }

    private fun parse(text: String, list: String = "commands") = Json.parseToJsonElement(text).jsonObject.getValue(list).jsonArray.map { Entry(it.jsonObject) }

    @Test
    fun `a command or option on one phone says why the other lacks it`() {
        val entries = parse(tree.root.resolve("protocol/commands.json").readText())
        assertTrue(entries.size > 50, "found only ${entries.size} commands")
        assertEquals(emptyList(), listProblems(entries))
    }

    @Test
    fun `a health type on one phone says why the other lacks it`() {
        val types = parse(tree.root.resolve("protocol/health-types.json").readText(), "types")
        assertTrue(types.size > 20, "found only ${types.size} types")
        assertEquals(emptyList(), listProblems(types))
    }

    @Test
    fun `missing and out-of-date reasons are found`() {
        val entries = parse(
            """{"commands": [
                {"name": "a", "platforms": ["android"]}, {"name": "b", "platforms": ["ios"], "onlyBecause": "x"},
                {"name": "c", "platforms": ["android", "ios"], "onlyBecause": "x"}, {"name": "relay", "platforms": ["relay"]},
                {"name": "d", "platforms": ["android"], "flags": {"p": true, "q": true}, "flagsOnlyBecause": {"p": "x"}},
                {"name": "d", "platforms": ["ios"], "flags": {"r": true}, "flagsOnlyBecause": {"s": "x"}},
                {"name": "e", "platforms": ["android"], "outputFields": ["id"]},
                {"name": "e", "platforms": ["ios"], "outputFields": ["id", "url"], "outputFieldsOnlyBecause": {"id": "x"}},
                {"name": "f", "platforms": ["android", "ios"], "outputFields": ["id", "url"], "outputFieldsOnlyBecause": {"url": "x", "gone": "x"}},
                {"name": "g", "platforms": ["android"], "flags": {"p": true}, "flagsOnlyBecause": {"q": "x"}, "outputFields": ["id"], "outputFieldsOnlyBecause": {"url": "x"}},
                {"name": "g", "platforms": ["ios"], "flags": {"p": true, "q": true}, "outputFields": ["id", "url"]}
            ]}""",
        )
        assertEquals(
            listOf(
                "a is on one phone only: add onlyBecause", "c is on both phones: remove onlyBecause",
                "d --q is on one phone only: add it to flagsOnlyBecause", "d --r is on one phone only: add it to flagsOnlyBecause",
                "d gives a reason for --s, which isn't only on that phone: remove it from flagsOnlyBecause",
                "e answers with url on one phone only: add it to outputFieldsOnlyBecause",
                "e gives a reason for id, which isn't only on that phone: remove it from outputFieldsOnlyBecause",
                "f gives a reason for gone, which isn't only on that phone: remove it from outputFieldsOnlyBecause",
                "g --q is on one phone only: add it to flagsOnlyBecause",
                "g gives a reason for --q, which isn't only on that phone: remove it from flagsOnlyBecause",
                "g answers with url on one phone only: add it to outputFieldsOnlyBecause",
                "g gives a reason for url, which isn't only on that phone: remove it from outputFieldsOnlyBecause",
            ),
            listProblems(entries),
        )
    }

    private companion object {
        val PHONES = setOf("android", "ios")
        const val FLAG_REASONS = "flagsOnlyBecause"
        const val FIELD_REASONS = "outputFieldsOnlyBecause"
    }
}
