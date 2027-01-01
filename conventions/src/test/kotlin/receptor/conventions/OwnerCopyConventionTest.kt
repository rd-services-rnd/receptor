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
    private val foldedKey = Regex("""(^|_)(learn_more|note|more)$""")
    private val tag = Regex("""<[^>]*>""")

    private fun fitsFold(text: String): Boolean = text.replace(tag, "").let { shown ->
        sentenceBreak.findAll(shown).count() < MAX_FOLDED_SENTENCES && word.findAll(shown).count() <= MAX_FOLDED_WORDS
    }

    private fun fits(text: String): Boolean =
        '\n' !in text && "\\n" !in text && !sentenceBreak.containsMatchIn(text) && word.findAll(text).count() <= MAX_WORDS

    @Test fun descriptionsAndSubtitlesFitOneShortSentence() {
        val rows = mutableMapOf<String, String>()
        for (file in listResourceFiles()) {
            val path = file.relativeTo(tree.root).invariantSeparatorsPath
            if (isStrings(file)) readStrings(file) { name, value -> if (rowKey.containsMatchIn(name)) rows["$path $name"] = value }
            if (file.name == "module.json") readDeclaration(Json.parseToJsonElement(file.readText()), path, rows)
        }
        requireFound("descriptions and subtitles", rows.size, 65)
        val failures = rows.filterValues { !fits(it) }
        assertTrue(failures.isEmpty(), failures.keys.joinToString("\n") { "$it needs one sentence of at most $MAX_WORDS words" })
    }

    @Test fun foldedNotesStayShortAndNoTextNamesAHostingCompany() {
        val texts = mutableMapOf<String, String>()
        for (file in listResourceFiles().filter(::isStrings)) {
            val path = file.relativeTo(tree.root).invariantSeparatorsPath
            readStrings(file) { name, value -> texts["$path $name"] = value }
        }
        requireFound("texts", texts.size, 1000)
        val notes = texts.filterKeys(foldedKey::containsMatchIn)
        requireFound("folded notes", notes.size, 5)
        val long = notes.filterValues { !fitsFold(it) }.keys.map { "$it needs at most $MAX_FOLDED_SENTENCES sentences and $MAX_FOLDED_WORDS words" }
        val naming = texts.filterValues { "Cloudflare" in it }.keys.map { "$it names a hosting company, which belongs in the Privacy Policy" }
        assertTrue((long + naming).isEmpty(), (long + naming).joinToString("\n"))
    }

    private fun listResourceFiles(): List<File> {
        val resources = ModuleFolder.entries.map { tree.getModuleFolder(it.moduleName).resolve("src/main/res") }.filter(File::isDirectory)
        requireFound("resource folders", resources.size, 5)
        return resources.flatMap { root -> root.walkTopDown().filter(File::isFile) }
    }

    private fun isStrings(file: File) = file.parentFile.name.startsWith("values") && file.extension == "xml"

    private fun readStrings(file: File, record: (String, String) -> Unit) {
        val factory = DocumentBuilderFactory.newInstance()
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        val nodes = factory.newDocumentBuilder().parse(file).documentElement.childNodes
        for (index in 0 until nodes.length) {
            val element = nodes.item(index) as? org.w3c.dom.Element ?: continue
            val name = element.getAttribute("name")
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

    @Test fun aFoldedNoteHoldsThreeShortSentencesAndNoMore() {
        assertTrue(fitsFold("We pass it on. We don't keep it. Our <a href=\"https://receptor.sh/privacy\">Privacy Policy</a> says more."))
        assertFalse(fitsFold("One. Two. Three. Four."))
        assertFalse(fitsFold(List(MAX_FOLDED_WORDS + 1) { "word" }.joinToString(" ")))
    }

    private companion object {
        const val MAX_FOLDED_SENTENCES = 3
        const val MAX_FOLDED_WORDS = 36
        const val MAX_WORDS = 12
    }
}
