package receptor.core.modules

import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.Wire
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CodeSlotRulesTest {
    @Test fun officialRuntimeMustBeSlotlessAndOfficialSlotsMustMatchPackageAndNetwork() {
        assertTrue(CodeSlotRules.isValidCandidate(Wire.FRONT_SHELL_PACKAGE, null, hasInternet = true))
        assertFalse(CodeSlotRules.isValidCandidate(Wire.FRONT_SHELL_PACKAGE, SandboxSlot.OFFLINE1, hasInternet = false))

        for (slot in SandboxSlot.entries) {
            assertTrue(CodeSlotRules.isValidCandidate(slot.packageName, slot, slot.hasInternet))
            assertFalse(CodeSlotRules.isValidCandidate(slot.packageName, slot, !slot.hasInternet))
            assertFalse(CodeSlotRules.isValidCandidate(slot.packageName, null, slot.hasInternet))
            val other = SandboxSlot.entries.first { it != slot }
            assertFalse(CodeSlotRules.isValidCandidate(slot.packageName, other, other.hasInternet))
        }
        assertFalse(CodeSlotRules.isValidCandidate("app.receptor.sandbox.offline9", SandboxSlot.OFFLINE1, hasInternet = false))
    }

    @Test fun officialRuntimeOnlyGroupsWithOfficialSlotPackagesAndThirdPartySlotsCheckNetwork() {
        assertTrue(
            CodeSlotRules.isValidGroupMember(
                Wire.FRONT_SHELL_PACKAGE,
                SandboxSlot.OFFLINE1.packageName,
                SandboxSlot.OFFLINE1,
                hasInternet = false,
            ),
        )
        assertTrue(
            CodeSlotRules.isValidGroupMember(
                Wire.FRONT_SHELL_PACKAGE,
                SandboxSlot.ONLINE2.packageName,
                SandboxSlot.ONLINE2,
                hasInternet = true,
            ),
        )
        assertFalse(
            CodeSlotRules.isValidGroupMember(
                Wire.FRONT_SHELL_PACKAGE,
                "test.slot.one",
                SandboxSlot.OFFLINE1,
                hasInternet = false,
            ),
        )
        assertFalse(
            CodeSlotRules.isValidGroupMember(
                "test.module.code",
                SandboxSlot.OFFLINE1.packageName,
                SandboxSlot.OFFLINE1,
                hasInternet = false,
            ),
        )
        assertTrue(
            CodeSlotRules.isValidGroupMember(
                "test.module.code",
                "test.slot.one",
                SandboxSlot.OFFLINE1,
                hasInternet = false,
            ),
        )
        assertFalse(
            CodeSlotRules.isValidGroupMember(
                "test.module.code",
                "test.slot.one",
                SandboxSlot.OFFLINE1,
                hasInternet = true,
            ),
        )
        assertTrue(
            CodeSlotRules.isValidGroupMember(
                "test.module.code",
                "test.slot.two",
                SandboxSlot.ONLINE1,
                hasInternet = true,
            ),
        )
        assertFalse(
            CodeSlotRules.isValidGroupMember(
                "test.module.code",
                "test.slot.two",
                SandboxSlot.ONLINE1,
                hasInternet = false,
            ),
        )
    }
}
