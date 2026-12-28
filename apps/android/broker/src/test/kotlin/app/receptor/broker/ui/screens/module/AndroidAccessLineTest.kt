package app.receptor.broker.ui.screens.module

import android.Manifest.permission
import android.content.pm.PermissionInfo
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AndroidAccessLineTest {
    private fun summarise(vararg permissions: String, hasInternet: Boolean = false, usesAccessibility: Boolean = false) =
        summariseAndroidAccess(permissions.toList(), hasInternet, usesAccessibility)

    @Test fun textPermissionsReadAsTwoPlainLines() {
        val summary = summarise(permission.RECEIVE_SMS, permission.READ_SMS, permission.SEND_SMS)
        assertEquals(listOf(AndroidAccessLine.READ_TEXTS, AndroidAccessLine.SEND_TEXTS), summary.lines)
        assertEquals(emptyList(), summary.others)
    }

    @Test fun locationAtAnyTimeReplacesTheNarrowerLine() {
        assertEquals(listOf(AndroidAccessLine.LOCATION), summarise(permission.ACCESS_COARSE_LOCATION).lines)
        assertEquals(
            listOf(AndroidAccessLine.BACKGROUND_LOCATION),
            summarise(permission.ACCESS_FINE_LOCATION, permission.ACCESS_BACKGROUND_LOCATION).lines,
        )
    }

    @Test fun allFilesReplacesPhotosAndMusic() {
        assertEquals(listOf(AndroidAccessLine.ALL_FILES), summarise(permission.MANAGE_EXTERNAL_STORAGE, permission.READ_MEDIA_IMAGES).lines)
    }

    @Test fun screenControlAndTheInternetAreShownFromWhatAndroidReports() {
        assertEquals(
            listOf(AndroidAccessLine.ACCESSIBILITY, AndroidAccessLine.INTERNET),
            summarise(hasInternet = true, usesAccessibility = true).lines,
        )
        assertEquals(emptyList(), summarise(permission.INTERNET).lines.filter { it != AndroidAccessLine.INTERNET })
    }

    @Test fun aPermissionWithNoPlainLineIsHandedOnRatherThanDropped() {
        assertEquals(listOf(permission.CAMERA), summarise(permission.CAMERA, permission.READ_SMS).others)
    }

    @Test fun onlyPermissionsTheOwnerGrantsAreListed() {
        assertTrue(isGrantedByOwner(PermissionInfo.PROTECTION_DANGEROUS, 0))
        assertTrue(isGrantedByOwner(PermissionInfo.PROTECTION_SIGNATURE, PermissionInfo.PROTECTION_FLAG_APPOP))
        assertFalse(isGrantedByOwner(PermissionInfo.PROTECTION_NORMAL, PermissionInfo.PROTECTION_FLAG_APPOP))
        assertFalse(isGrantedByOwner(PermissionInfo.PROTECTION_SIGNATURE, 0))
    }
}
