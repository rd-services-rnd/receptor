package app.receptor.module.screen

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import receptor.core.modules.screen.ScreenLimits
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenReply
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

internal object ScreenCapture {
    class Captured(val reply: ScreenReply.Screenshot, val png: ByteArray)

    suspend fun capture(service: ScreenService, pkg: String): Captured {
        val root = service.requireFront(pkg)
        val windowId = root.windowId
        val revision = service.windowRevision
        val before = ScreenWindows.read(service, windowId)
        require(before.singleOrNull { it.id == windowId }?.packageName == pkg)
        val bitmap = captureWindow(service, windowId) ?: run {
            service.requireFront(pkg, windowId)
            throw ModuleCallFailure(ScreenRefusal.FAILED)
        }
        try {
            service.clearCache()
            service.requireFront(pkg, windowId)
            val after = ScreenWindows.read(service, windowId)
            if (before != after || revision != service.windowRevision) throw ModuleCallFailure(ScreenRefusal.MOVED)
            val reply = ScreenReply.Screenshot(bitmap.width, bitmap.height, after)
            val png = withContext(Dispatchers.Default) {
                val output = BoundedPng()
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, output)) throw ModuleCallFailure(ScreenRefusal.FAILED)
                output.toByteArray()
            }
            service.requireFront(pkg, windowId)
            return Captured(reply, png)
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun requireUnprotected(service: ScreenService, windowId: Int) {
        val safe = suspendCancellableCoroutine { result ->
            service.takeScreenshotOfWindow(windowId, service.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                    screenshot.hardwareBuffer.close()
                    result.resume(true)
                }

                override fun onFailure(errorCode: Int) {
                    if (errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) service.guard.markSecure(windowId)
                    ScreenLog.recordFailure("The capture check before a PIN failed with code $errorCode")
                    result.resume(false)
                }
            })
        }
        if (!safe) service.guard.refuse()
    }

    private suspend fun captureWindow(service: ScreenService, windowId: Int): Bitmap? =
        suspendCancellableCoroutine { result ->
            service.takeScreenshotOfWindow(windowId, service.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(screenshot: AccessibilityService.ScreenshotResult) {
                    val copy = screenshot.hardwareBuffer.use { buffer ->
                        if (buffer.width !in 1..ScreenLimits.IMAGE_MAX_EDGE_PX || buffer.height !in 1..ScreenLimits.IMAGE_MAX_EDGE_PX) {
                            null
                        } else {
                            Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)?.let { hardware ->
                                try { hardware.copy(Bitmap.Config.ARGB_8888, false) } finally { hardware.recycle() }
                            }
                        }
                    }
                    result.resume(copy) { _, bitmap, _ -> bitmap?.recycle() }
                }

                override fun onFailure(errorCode: Int) {
                    if (errorCode == AccessibilityService.ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) service.guard.markSecure(windowId)
                    result.resume(null)
                }
            })
        }

    private const val PNG_QUALITY = 100

    private class BoundedPng : ByteArrayOutputStream() {
        override fun write(buffer: ByteArray, offset: Int, length: Int) {
            requireRoomFor(length)
            super.write(buffer, offset, length)
        }

        override fun write(value: Int) {
            requireRoomFor(1)
            super.write(value)
        }

        private fun requireRoomFor(byteCount: Int) {
            if (byteCount <= ScreenLimits.PNG_MAX_BYTES - size()) return
            ScreenLog.recordFailure("The screen picture is over ${ScreenLimits.PNG_MAX_BYTES} bytes")
            throw ModuleCallFailure(ScreenRefusal.FAILED)
        }
    }
}
