package app.receptor.broker

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

object StringsXml {
    private fun readElements(path: String): List<Element> {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path))
        val elements = document.getElementsByTagName("string")
        return (0 until elements.length).map { elements.item(it) as Element }
    }

    private fun readStrings(path: String): Map<String, String> = readElements(path)
        .associate { it.getAttribute("name") to it.textContent.replace("\\'", "'").replace("\\\"", "\"") }

    val texts: Map<String, String> by lazy { readStrings("src/main/res/values/strings.xml") + readStrings("../uikit/src/main/res/values/strings.xml") }

    val textsFromApi36: Map<String, String> by lazy { readStrings("src/main/res/values-v36/strings.xml") }

    val runtimeTexts: Map<String, String> by lazy { readStrings("../runtime/src/main/res/values/strings.xml") }

    fun toTextsAt(sdkLevel: Int): Map<String, String> = if (sdkLevel >= 36) texts + textsFromApi36 else texts

    private val names = listOf(R.string::class.java, app.receptor.uikit.R.string::class.java).flatMap { it.fields.toList() }

    fun getNameOf(id: Int): String = names.first { it.getInt(null) == id }.name

    fun getText(id: Int): String = texts.getValue(getNameOf(id))
}
