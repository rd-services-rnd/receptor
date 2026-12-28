package app.receptor.module.screen

import android.app.KeyguardManager
import receptor.core.apps.SystemPackages
import receptor.core.modules.screen.ScreenRefusal

internal enum class PinWindowCheck { CAPTURE, LOCK_SCREEN, UNLOCKED }

internal fun findPinWindowCheck(packageName: String, isPhoneLocked: Boolean): PinWindowCheck = when {
    packageName != SystemPackages.SYSTEM_UI -> PinWindowCheck.CAPTURE
    isPhoneLocked -> PinWindowCheck.LOCK_SCREEN
    else -> PinWindowCheck.UNLOCKED
}

internal fun ScreenService.isPhoneLocked(): Boolean = getSystemService(KeyguardManager::class.java).isKeyguardLocked

internal suspend fun requirePinWindow(service: ScreenService, packageName: String, windowId: Int) {
    when (findPinWindowCheck(packageName, service.isPhoneLocked())) {
        PinWindowCheck.CAPTURE -> ScreenCapture.requireUnprotected(service, windowId)
        PinWindowCheck.LOCK_SCREEN -> Unit
        PinWindowCheck.UNLOCKED -> throw ModuleCallFailure(ScreenRefusal.MOVED)
    }
}
