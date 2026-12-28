package receptor.core.files

import kotlin.test.Test
import kotlin.test.assertEquals

class AppStorageTest {
    @Test fun sharedStorageIncludesBothRootsButExcludesPrefixCollisions() {
        for (root in listOf("/sdcard", "/storage")) {
            assertEquals(true, AppStorage.isInsideSharedStorage(root))
            assertEquals(true, AppStorage.isInsideSharedStorage("$root/file"))
            assertEquals(false, AppStorage.isInsideSharedStorage("${root}x/file"))
        }
    }
}
