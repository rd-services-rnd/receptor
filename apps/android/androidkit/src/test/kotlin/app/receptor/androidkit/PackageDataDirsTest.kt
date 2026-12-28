package app.receptor.androidkit

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PackageDataDirsTest {
    @Test fun returnsTheDataDirectoryForAnInstalledPackage() {
        val dirs = PackageDataDirs { packageName ->
            if (packageName == "app.receptor.runtime") "/data/user/0/app.receptor.runtime" else null
        }

        assertEquals("/data/user/0/app.receptor.runtime", dirs.find("app.receptor.runtime"))
    }

    @Test fun returnsNullWhenThePackageIsMissing() {
        val dirs = PackageDataDirs { null }

        assertNull(dirs.find("app.receptor.missing"))
    }
}
