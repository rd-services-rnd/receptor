package app.receptor.uikit.fingerprint

import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import app.receptor.uikit.R

fun findFingerprintProblem(context: Context): FingerprintProblem? =
    findStrongBiometricProblem(checkStrongBiometric(context), context::getString)

internal fun checkStrongBiometric(context: Context): Int =
    context.getSystemService(BiometricManager::class.java).canAuthenticate(BIOMETRIC_STRONG)

internal fun findStrongBiometricProblem(status: Int, getString: (Int) -> String): FingerprintProblem? = when (status) {
    BiometricManager.BIOMETRIC_SUCCESS -> null
    BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> FingerprintProblem.NoneEnrolled
    BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> FingerprintProblem.Failed(getString(R.string.common_fingerprint_no_sensor))
    BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> FingerprintProblem.Failed(getString(R.string.common_fingerprint_sensor_unavailable))
    else -> FingerprintProblem.Unavailable
}
