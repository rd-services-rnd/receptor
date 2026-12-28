package app.receptor.broker

import app.receptor.broker.phone.BuildInfo
import app.receptor.broker.ui.isInstalled
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PackageLookupTest {
    private class MissingPackage : Exception()

    @Test fun `findInstalled returns null and records no failure when package is missing`() {
        val failures = mutableListOf<String>()
        val expected = mutableListOf<String>()
        val found = BuildInfo.findInstalled(
            readPackage = { throw MissingPackage() },
            isNotFound = { it is MissingPackage },
            recordFailure = failures::add,
            recordExpectedFailure = expected::add,
            isExpectedFailure = { it is SecurityException },
        )
        assertNull(found)
        assertEquals(emptyList(), failures)
        assertEquals(emptyList(), expected)
    }

    @Test fun `findInstalled returns metadata and logs nothing when package is installed`() {
        val failures = mutableListOf<String>()
        val expected = mutableListOf<String>()
        val info = BuildInfo("1.0", 10L, "abc", "main", "2026-12-07")
        val found = BuildInfo.findInstalled(
            readPackage = { info },
            isNotFound = { it is MissingPackage },
            recordFailure = failures::add,
            recordExpectedFailure = expected::add,
            isExpectedFailure = { it is SecurityException },
        )
        assertEquals(info, found)
        assertEquals(emptyList(), failures)
        assertEquals(emptyList(), expected)
    }

    @Test fun `findInstalled still logs unexpected failures and expected security failures`() {
        val failures = mutableListOf<String>()
        val expected = mutableListOf<String>()
        assertNull(
            BuildInfo.findInstalled(
                readPackage = { throw IllegalStateException("unexpected") },
                isNotFound = { it is MissingPackage },
                recordFailure = failures::add,
                recordExpectedFailure = expected::add,
                isExpectedFailure = { it is SecurityException },
            ),
        )
        assertNull(
            BuildInfo.findInstalled(
                readPackage = { throw SecurityException("denied") },
                isNotFound = { it is MissingPackage },
                recordFailure = failures::add,
                recordExpectedFailure = expected::add,
                isExpectedFailure = { it is SecurityException },
            ),
        )
        assertEquals(listOf("Installed build metadata lookup failed"), failures)
        assertEquals(listOf("Installed build metadata lookup failed"), expected)
    }

    @Test fun `isInstalled returns false and records no failure when package is missing`() {
        val failures = mutableListOf<String>()
        val expected = mutableListOf<String>()
        val installed = isInstalled(
            readPackage = { throw MissingPackage() },
            isNotFound = { it is MissingPackage },
            recordFailure = failures::add,
            recordExpectedFailure = expected::add,
            isExpectedFailure = { it is SecurityException },
        )
        assertFalse(installed)
        assertEquals(emptyList(), failures)
        assertEquals(emptyList(), expected)
    }

    @Test fun `isInstalled returns true when package exists and logs unexpected failures`() {
        val failures = mutableListOf<String>()
        val expected = mutableListOf<String>()
        assertTrue(
            isInstalled(
                readPackage = { Any() },
                isNotFound = { it is MissingPackage },
                recordFailure = failures::add,
                recordExpectedFailure = expected::add,
                isExpectedFailure = { it is SecurityException },
            ),
        )
        assertFalse(
            isInstalled(
                readPackage = { throw IllegalStateException("unexpected") },
                isNotFound = { it is MissingPackage },
                recordFailure = failures::add,
                recordExpectedFailure = expected::add,
                isExpectedFailure = { it is SecurityException },
            ),
        )
        assertEquals(listOf("Installed package lookup failed"), failures)
        assertEquals(emptyList(), expected)
    }
}
