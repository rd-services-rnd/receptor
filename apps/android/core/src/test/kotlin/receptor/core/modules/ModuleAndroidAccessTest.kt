package receptor.core.modules

import receptor.core.prefs.StoredModule
import receptor.core.sha256
import receptor.core.toHex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ModuleAndroidAccessTest {
    private val digest = sha256("cert".toByteArray()).toHex()
    private val declaration = ModuleDeclaration.parse(ModuleExample.json)

    @Test fun permissionNamesAreDottedIdentifiersWithinTheLengthCap() {
        assertTrue(AndroidPermissionName.isValid("android.permission.INTERNET"))
        assertTrue(AndroidPermissionName.isValid("com.example.permission.C2D_MESSAGE"))
        assertFalse(AndroidPermissionName.isValid("INTERNET"))
        assertFalse(AndroidPermissionName.isValid("android.permission."))
        assertFalse(AndroidPermissionName.isValid("android.permission.A B"))
        assertFalse(AndroidPermissionName.isValid("a." + "b".repeat(AndroidPermissionName.MAX_CHARS)))
    }

    @Test fun selectingKeepsSortedDistinctValidNamesAndCountsTheRest() {
        val tooMany = List(AndroidPermissionName.MAX_COUNT + 2) { "x.p%04d".format(it) }

        val small = AndroidPermissionName.select(listOf("b.two", "a.one", "b.two", "bad name", "x"))
        assertEquals(listOf("a.one", "b.two"), small.valid)
        assertEquals(2, small.skippedCount)

        val capped = AndroidPermissionName.select(tooMany)
        assertEquals(AndroidPermissionName.MAX_COUNT, capped.valid.size)
        assertEquals(2, capped.skippedCount)
    }

    @Test fun askingForMoreNamesThanTheLimitIsOverItEvenWhenSomeAreInvalid() {
        val atLimit = List(AndroidPermissionName.MAX_COUNT) { "x.p$it" }

        assertFalse(AndroidPermissionName.select(atLimit).isOverLimit)
        assertTrue(AndroidPermissionName.select(atLimit + "bad name").isOverLimit)
    }

    @Test fun everyNameIsListedWithAndroidsOwnFirst() {
        val madeUp = List(20) { "a.a%02d".format(it) }

        val listed = AndroidPermissionName.listAndroidFirst(madeUp + "android.permission.READ_SMS" + "android.permission.CAMERA")

        assertEquals(listOf("android.permission.CAMERA", "android.permission.READ_SMS") + madeUp, listed)
    }

    @Test fun anUpdateThatAddsAPermissionOrInternetNeedsApproval() {
        val approved = ApprovedModule.approve("pkg.screen", 1, setOf(digest), declaration, ModuleAndroidAccess(listOf("a.one"), false))

        val same = ModuleChange.compare(approved, declaration, ModuleAndroidAccess(listOf("a.one"), false))
        assertFalse(same.needsApproval)
        val fewer = ModuleChange.compare(approved, declaration, ModuleAndroidAccess.NONE)
        assertFalse(fewer.needsApproval)

        val more = ModuleChange.compare(approved, declaration, ModuleAndroidAccess(listOf("a.one", "b.two"), true))
        assertEquals(setOf("b.two"), more.newPermissions)
        assertTrue(more.addsInternet)
        assertTrue(more.needsApproval)
    }

    @Test fun anEnabledModuleThatGainsAccessIsTurnedOffAndAsksAgain() {
        val approved = ApprovedModule.approve("pkg.screen", 1, setOf(digest), declaration)

        val evaluated = ModuleEvaluation.evaluate(
            "pkg.screen", DeclarationResult.Valid(declaration), approved, signersMatch = true, ModuleAndroidAccess(emptyList(), true),
        )

        assertTrue(evaluated.shouldDisable)
        assertEquals(emptySet(), evaluated.effectiveInterfaces)
        assertTrue((evaluated.status as ModuleStatus.NeedsReapproval).change.addsInternet)
    }

    @Test fun aDisabledModuleStillShowsWhatIsNewButIsNotDisabledAgain() {
        val disabled = ApprovedModule.approve("pkg.screen", 1, setOf(digest), declaration).withState(ApprovedModule.State.DISABLED)

        val evaluated = ModuleEvaluation.evaluate(
            "pkg.screen", DeclarationResult.Valid(declaration), disabled, signersMatch = true, ModuleAndroidAccess(listOf("a.one"), false),
        )

        assertFalse(evaluated.shouldDisable)
        assertEquals(setOf("a.one"), (evaluated.status as ModuleStatus.NeedsReapproval).change.newPermissions)
    }

    @Test fun storedAccessRoundTripsAndARowWithoutItReadsAsNoAccess() {
        val approved = ApprovedModule.approve("pkg.screen", 1, setOf(digest), declaration, ModuleAndroidAccess(listOf("a.one"), true))
        val stored = StoredModule.toStored(approved)

        assertEquals(approved, StoredModule.parse(stored) { error(it) })
        val bare = stored.replace(Regex(",\"permissions\":\\[[^\\]]*\\],\"hasInternet\":true"), "")
        assertEquals(ModuleAndroidAccess.NONE, StoredModule.parse(bare) { error(it) }?.access)
        assertNull(StoredModule.parse(stored.replace("a.one", "bad name")) { })
    }

    @Test fun offDetailsNameThePackageAndTheReason() {
        for (reason in ModuleOffReason.entries) {
            val detail = ModuleOffReason.toDetail("pkg.screen", reason)
            assertEquals(reason, ModuleOffReason.find(detail))
            assertEquals("pkg.screen", ModuleOffReason.findPackage(detail))
        }
        assertNull(ModuleOffReason.find("pkg.screen"))
        assertEquals("pkg.screen", ModuleOffReason.findPackage("pkg.screen"))
    }
}
