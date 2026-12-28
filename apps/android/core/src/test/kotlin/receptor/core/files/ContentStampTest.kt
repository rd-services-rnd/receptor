package receptor.core.files

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class ContentStampTest {
    private val report = ContentStamp.FileState("/files/report.txt", 10, 1_000, 2_000)
    private val photo = ContentStamp.FileState("/files/photo.jpg", 20, 3_000, 4_000)
    private val stamp = ContentStamp.build("/files", listOf(report, photo))

    @Test fun `the order the files are listed in makes no difference`() {
        assertEquals(stamp, ContentStamp.build("/files", listOf(photo, report)))
    }

    @Test fun `every change to a file or to the list gives another stamp`() {
        val changed = listOf(
            listOf(report.copy(sizeBytes = 11), photo),
            listOf(report.copy(modifiedNs = 1_001), photo),
            listOf(report.copy(changedNs = 2_001), photo),
            listOf(report.copy(path = "/files/other.txt"), photo),
            listOf(report),
            listOf(report, photo, photo.copy(path = "/files/new.jpg")),
        ).map { ContentStamp.build("/files", it) } + ContentStamp.build("/elsewhere", listOf(report, photo))
        assertEquals(changed.size, changed.toSet().size)
        changed.forEach { assertNotEquals(stamp, it) }
    }
}
