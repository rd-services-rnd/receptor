package app.receptor.uikit.fingerprint

import android.content.Intent
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.provider.Settings

object SecurityIntents {
    fun buildEnrol(): Intent =
        Intent(Settings.ACTION_BIOMETRIC_ENROLL).putExtra(Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED, BIOMETRIC_STRONG)

    fun buildSettings(): Intent = Intent(Settings.ACTION_SECURITY_SETTINGS)
}
