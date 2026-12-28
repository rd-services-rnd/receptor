package receptor.core.modules

import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.Wire

object CodeSlotRules {
    const val OFFICIAL_MODULE_ID = "app.receptor.module.code"

    fun isValidCandidate(
        packageName: String,
        slot: SandboxSlot?,
        hasInternet: Boolean,
    ): Boolean {
        if (packageName == Wire.FRONT_SHELL_PACKAGE) return slot == null
        if (packageName.startsWith(SandboxSlot.PACKAGE_PREFIX)) {
            val expected = SandboxSlot.findByPackage(packageName) ?: return false
            return slot == expected && hasInternet == expected.hasInternet
        }
        return slot == null || hasInternet == slot.hasInternet
    }

    fun isValidGroupMember(
        primaryPackageName: String,
        slotPackageName: String,
        slot: SandboxSlot,
        hasInternet: Boolean,
    ): Boolean {
        if (!isValidCandidate(primaryPackageName, null, hasInternet = false)) return false
        if (!isValidCandidate(slotPackageName, slot, hasInternet)) return false
        val isOfficialPrimary = primaryPackageName == Wire.FRONT_SHELL_PACKAGE
        val isOfficialSlot = SandboxSlot.findByPackage(slotPackageName) != null
        return isOfficialPrimary == isOfficialSlot
    }
}
