package receptor.core.cli

import receptor.core.prefs.StoredHiddenApps
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class StoredHiddenAppsTest {
    @Test fun packagesKeepPrimitiveCoercionOrderAndDuplicates() {
        val cases = listOf(null to emptySet(), "" to emptySet(), " \n" to emptySet(), "[]" to emptySet(),
            "[\"p\",\"p\",\" q \",\"\",null,true,123]" to setOf("p", " q ", "", "null", "true", "123"))
        for ((stored, expected) in cases) assertEquals(expected, StoredHiddenApps.parsePackages(stored))
        assertFailsWith<IllegalArgumentException> { StoredHiddenApps.parsePackages("{}") }
        assertFailsWith<IllegalArgumentException> { StoredHiddenApps.parsePackages("[[]]") }
        assertFailsWith<IllegalArgumentException> { StoredHiddenApps.parsePackages("bad") }
    }
}
