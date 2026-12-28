package receptor.core.files

import kotlin.test.Test
import kotlin.test.assertEquals

class FileSizeTest {
    @Test fun `a size is told in whole megabytes of a million bytes, rounded down`() {
        assertEquals("0 MB", FileSize.toMegabytesText(999_999))
        assertEquals("1 MB", FileSize.toMegabytesText(1_000_000))
        assertEquals("4 MB", FileSize.toMegabytesText(4 * 1024 * 1024))
        assertEquals("500 MB", FileSize.toMegabytesText(500 * FileSize.BYTES_PER_MB))
    }

    @Test fun `the upload limit is one sentence that names the Receptor address and the size`() {
        assertEquals("Uploads through the Receptor address can be up to 4 MB.", FileSize.toUploadLimitText(4 * 1024 * 1024))
    }
}
