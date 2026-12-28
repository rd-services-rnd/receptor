package receptor.conventions

import kotlin.test.Test
import kotlin.test.assertEquals

class OwnerWriteConventionTest {
    @Test fun `a page never opens a database transaction without the audit log's lock`() {
        val pages = tree.kotlinFiles(ModuleFolder.BROKER.moduleName).filter { "/src/main/" in it.path && "/ui/" in it.path }
        requireFound("the broker's pages", pages.size, 50)
        assertEquals(emptyList(), pages.filter { BARE_TRANSACTION in it.text }.map { it.path })
    }

    private companion object {
        const val BARE_TRANSACTION = "db.transaction"
    }
}
