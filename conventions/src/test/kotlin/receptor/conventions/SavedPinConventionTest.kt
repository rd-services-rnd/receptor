package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class SavedPinConventionTest {
    @Test fun nothingInCoreOrTheBrokerRevealsASavedPin() {
        val files = listOf("core", "broker").flatMap(tree::kotlinFiles).filter { "/src/main/" in it.path }
        requireFound("core and broker main Kotlin files", files.size, 200)
        val callers = files.filter { REVEAL in it.text }.map { it.path.substringAfterLast('/') }.toSet()
        assertEquals(REVEALERS, callers)
    }

    @Test fun noSavedStateHoldsAPin() {
        val files = tree.kotlinFiles("broker").filter { "/src/main/" in it.path && "/ui/" in it.path }
        requireFound("broker UI Kotlin files", files.size, 20)
        val found = files.flatMap { file -> listSavedPinHolders(file.text).map { "${file.path}: $it" } }
        assertEquals(emptyList(), found)
    }

    @Test fun aPinHolderIsFoundByAWholeWordOfItsName() {
        assertEquals(listOf("pin"), listSavedPinHolders("var pin by rememberSaveable(pkg) { mutableStateOf(\"\") }"))
        assertEquals(listOf("unlockPin"), listSavedPinHolders("val unlockPin = rememberSaveable { mutableStateOf(\"\") }"))
        assertEquals(listOf("pinText"), listSavedPinHolders("var pinText by rememberSaveable { mutableStateOf(\"\") }"))
        assertEquals(emptyList(), listSavedPinHolders("var typing by rememberSaveable(pkg) { mutableStateOf(false) }"))
        assertEquals(emptyList(), listSavedPinHolders("var pinned by rememberSaveable { mutableStateOf(false) }"))
        assertEquals(emptyList(), listSavedPinHolders("var pin by remember { mutableStateOf(\"\") }"))
    }

    private companion object {
        const val REVEAL = "revealDigitsToSealOrType"
        val REVEALERS = setOf("SavedPin.kt")
        val SAVED_HOLDER = Regex("""\b(?:val|var)\s+(\w+)\s+(?:by|=)\s+rememberSaveable\b""")
        val CAMEL_WORD = Regex("""[A-Z]?[a-z0-9]+|[A-Z]+(?![a-z])""")

        fun listSavedPinHolders(text: String): List<String> = SAVED_HOLDER.findAll(text).map { it.groupValues[1] }
            .filter { name -> CAMEL_WORD.findAll(name).any { it.value.equals("pin", ignoreCase = true) } }.toList()
    }
}
