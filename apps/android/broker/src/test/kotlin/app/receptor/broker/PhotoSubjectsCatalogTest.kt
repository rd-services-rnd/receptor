package app.receptor.broker

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PhotoSubjectsCatalogTest {
    @Test fun publishedSubjectsAreSortedAndUnique() {
        val labels = File("src/main/assets/photo-subjects-mlkit.txt").readLines()
        assertEquals(430, labels.size)
        assertTrue(labels.none { it.isBlank() })
        assertEquals(labels.distinct().sorted(), labels)
        for (label in listOf("Cat", "Dog", "Food", "Receipt", "Pixie-bob")) assertTrue(label in labels, label)
        for (label in listOf("Document", "Text", "Tree", "Water", "Book")) assertFalse(label in labels, label)
    }
}
