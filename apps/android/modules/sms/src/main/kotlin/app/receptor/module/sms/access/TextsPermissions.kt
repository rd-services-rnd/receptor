package app.receptor.module.sms.access

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import app.receptor.module.sms.findDefaultTextsSubscription

internal enum class TextsNeed { PERMISSION, WAY_PAST_REFUSAL, DEFAULT_SIM, NOTHING }

internal data class TextsPermissions(val canRead: Boolean, val canReceive: Boolean, val canSend: Boolean, val hasDefaultSim: Boolean) {
    fun toNeed(isRefused: Boolean): TextsNeed = when {
        canRead && canReceive && canSend -> if (hasDefaultSim) TextsNeed.NOTHING else TextsNeed.DEFAULT_SIM
        isRefused -> TextsNeed.WAY_PAST_REFUSAL
        else -> TextsNeed.PERMISSION
    }

    companion object {
        val ALL = listOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS)

        fun get(context: Context): TextsPermissions {
            val (canRead, canReceive, canSend) = ALL.map { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
            return TextsPermissions(canRead, canReceive, canSend, hasDefaultSim = findDefaultTextsSubscription() != null)
        }
    }
}
