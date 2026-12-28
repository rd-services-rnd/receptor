package receptor.conventions

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OwnerCopyConventionTest {
    private val rowKey = Regex("""(^|_)(description|desc|subtitle|summary|line)(_|$)""")
    private val sentenceBreak = Regex("""[.!?…]+[”’"')]*\s+\S""")
    private val word = Regex("""\S+""")

    private fun fits(text: String): Boolean =
        '\n' !in text && "\\n" !in text && !sentenceBreak.containsMatchIn(text) && word.findAll(text).count() <= MAX_WORDS

    @Test fun descriptionsAndSubtitlesFitOneShortSentence() {
        val rows = mutableMapOf<String, String>()
        val resources = ModuleFolder.entries.map { tree.getModuleFolder(it.moduleName).resolve("src/main/res") }.filter(File::isDirectory)
        requireFound("resource folders", resources.size, 5)
        for (root in resources) {
            for (file in root.walkTopDown().filter { it.isFile }) {
                val path = file.relativeTo(tree.root).invariantSeparatorsPath
                if (file.parentFile.name.startsWith("values") && file.extension == "xml") {
                    readStrings(file) { name, value -> rows["$path $name"] = value }
                }
                if (file.name == "module.json") readDeclaration(Json.parseToJsonElement(file.readText()), path, rows)
            }
        }
        requireFound("descriptions and subtitles", rows.size, 65)
        val failures = rows.filterValues { !fits(it) }
        assertTrue(failures.isEmpty(), failures.keys.joinToString("\n") { "$it needs one sentence of at most $MAX_WORDS words" })
    }

    private fun readStrings(file: File, record: (String, String) -> Unit) {
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        val nodes = factory.newDocumentBuilder().parse(file).documentElement.childNodes
        for (index in 0 until nodes.length) {
            val element = nodes.item(index) as? org.w3c.dom.Element ?: continue
            val name = element.getAttribute("name")
            if (!rowKey.containsMatchIn(name)) continue
            if (element.tagName == "string") record(name, element.textContent)
            val items = element.getElementsByTagName("item")
            for (item in 0 until items.length) record("$name[$item]", items.item(item).textContent)
        }
    }

    private fun readDeclaration(value: JsonElement, path: String, rows: MutableMap<String, String>) {
        when (value) {
            is JsonArray -> value.forEachIndexed { index, child -> readDeclaration(child, "$path[$index]", rows) }
            is JsonObject -> value.forEach { (key, child) ->
                if (rowKey.containsMatchIn(key)) rows["$path.$key"] = child.jsonPrimitive.content
                else readDeclaration(child, "$path.$key", rows)
            }
            else -> Unit
        }
    }

    @Test fun aShortRowCanContainAnAddressButNotAnotherSentenceOrLine() {
        assertTrue(fits("Open receptor.sh on your phone."))
        assertTrue(fits(List(MAX_WORDS) { "word" }.joinToString(" ")))
        assertFalse(fits(List(MAX_WORDS + 1) { "word" }.joinToString(" ")))
        assertFalse(fits("Allow access? Choose an app."))
        assertFalse(fits("One. Another."))
        assertFalse(fits("One\\nAnother"))
    }

    private companion object {
        const val MAX_WORDS = 12
    }
}
