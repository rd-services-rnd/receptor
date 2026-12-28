package app.receptor.sandbox

import receptor.core.sandbox.SandboxSlot
import kotlin.test.Test
import kotlin.test.assertEquals

class SandboxFlavoursTest {
    private val flavours = BuildConfig.FLAVOUR_TABLE.split(',').associate { entry ->
        val (key, rest) = entry.split('=')
        val (packageName, hasInternet) = rest.split(':')
        key to (packageName to hasInternet.toBooleanStrict())
    }

    @Test fun theBuildHasOneFlavourPerSandboxSlotWithItsPackageAndNetwork() {
        assertEquals(SandboxSlot.entries.associate { it.key to (it.packageName to it.hasInternet) }, flavours)
    }

    @Test fun thisFlavoursPackageIsASandboxSlot() {
        assertEquals(BuildConfig.APPLICATION_ID, SandboxSlot.findByPackage(BuildConfig.APPLICATION_ID)?.packageName)
    }
}
