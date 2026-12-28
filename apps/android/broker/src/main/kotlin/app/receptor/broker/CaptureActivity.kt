package app.receptor.broker

import app.receptor.broker.notify.BrokerNotifications
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaActionSound
import android.os.Bundle
import android.util.Size
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import app.receptor.broker.phone.COUNTDOWN_SECONDS
import app.receptor.broker.phone.CameraRequests
import app.receptor.broker.phone.CapturePanel
import app.receptor.broker.ui.BrokerTheme
import app.receptor.uikit.theme.ReceptorTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import receptor.core.cli.AgentLabel
import receptor.core.cli.CamPhoto
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import java.io.ByteArrayOutputStream

class CaptureActivity : ComponentActivity() {
    private val requests get() = BrokerApp.of(this).camera
    private lateinit var request: CameraRequests.Request
    private lateinit var controller: LifecycleCameraController
    private val sound = MediaActionSound()
    private var started = false
    private var streaming = false
    private var seconds by mutableIntStateOf(0)
    private var flash by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        request = requests.claim() ?: return finish()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setHideOverlayWindows(true)
        sound.load(MediaActionSound.SHUTTER_CLICK)
        controller = LifecycleCameraController(this)
        controller.setEnabledUseCases(CameraController.IMAGE_CAPTURE)
        controller.imageCaptureResolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(ResolutionStrategy(PHOTO_SIZE, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .build()
        val front = request.lens == CamPhoto.Lens.FRONT
        controller.cameraSelector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val preview = PreviewView(this)
        preview.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        preview.controller = controller
        preview.previewStreamState.observe(this) {
            streaming = it == PreviewView.StreamState.STREAMING
            if (streaming && seconds == 0 && !started && hasWindowFocus()) countdown()
            if (!streaming && seconds > 0 && !started) interrupt()
        }
        val sender = AgentLabel.build(request.call.caller)
        lifecycleScope.launch {
            BrokerApp.of(this@CaptureActivity).changes.collect { canCapture() }
        }
        setContent {
            BrokerTheme(dark = true) {
                val colours = ReceptorTheme.colors
                Box(Modifier.fillMaxSize().background(colours.bg).safeDrawingPadding()) {
                    AndroidView({ preview }, Modifier.fillMaxSize())
                    CapturePanel(sender, front, seconds, ::interrupt, Modifier.align(Alignment.BottomCenter))
                    if (flash) Box(Modifier.fillMaxSize().background(colours.text))
                }
            }
        }
        request.result.invokeOnCompletion { runOnUiThread { finish() } }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!::request.isInitialized || isFinishing) return
        if (!hasFocus || isInMultiWindowMode) return interrupt()
        if (!canCapture()) return
        try {
            controller.bindToLifecycle(this)
        } catch (failure: RuntimeException) {
            unavailable()
        }
    }

    private fun countdown() {
        BrokerNotifications.showCamera(this, AgentLabel.build(request.call.caller), request.lens == CamPhoto.Lens.FRONT)
        lifecycleScope.launch {
            for (remaining in COUNTDOWN_SECONDS downTo 1) {
                seconds = remaining
                delay(SECOND_MS)
                if (!canCapture()) return@launch
            }
            if (!streaming) return@launch interrupt()
            started = true
            seconds = 0
            try {
                controller.takePicture(mainExecutor, callback)
            } catch (failure: RuntimeException) {
                unavailable()
            }
        }
    }

    private val callback = object : ImageCapture.OnImageCapturedCallback() {
        override fun onCaptureStarted() {
            if (!canCapture()) return
            sound.play(MediaActionSound.SHUTTER_CLICK)
            flash = true
            lifecycleScope.launch {
                delay(FLASH_MS)
                flash = false
            }
        }

        override fun onCaptureSuccess(image: ImageProxy) {
            if (!canCapture()) return image.close()
            lifecycleScope.launch {
                try {
                    val photo = image.use { withContext(Dispatchers.Default) { it.toPhoto() } }
                    if (canCapture()) request.result.complete(photo)
                } catch (failure: RuntimeException) {
                    unavailable()
                }
            }
        }

        override fun onError(exception: ImageCaptureException) = unavailable()
    }

    private fun ImageProxy.toPhoto(): CamPhoto.Photo {
        val bitmap = toBitmap()
        val rotation = Matrix().apply { postRotate(imageInfo.rotationDegrees.toFloat()) }
        val upright = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, rotation, true)
        val bytes = ByteArrayOutputStream()
        check(upright.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, bytes))
        return CamPhoto.Photo(bytes.toByteArray(), upright.width, upright.height)
    }

    private fun canCapture(): Boolean {
        if (isFinishing || !request.result.isActive || !hasWindowFocus()) return false
        try {
            requests.checkAccess(request.call)
        } catch (failure: CommandFailure) {
            BrokerLog.recordFailure("Camera access changed")
            request.result.completeExceptionally(failure)
            return false
        }
        return true
    }

    private fun unavailable() {
        BrokerLog.recordFailure("Camera capture failed")
        request.result.completeExceptionally(Reasons.fail(Reason.UNAVAILABLE, "Camera unavailable. Try the other lens."))
    }

    private fun interrupt() {
        if (::request.isInitialized) request.result.completeExceptionally(Reasons.fail(Reason.DECLINED, "Photo cancelled."))
    }

    override fun onPause() {
        interrupt()
        if (::controller.isInitialized) controller.unbind()
        super.onPause()
    }

    override fun onDestroy() {
        BrokerNotifications.clearCamera(this)
        sound.release()
        super.onDestroy()
    }

    private companion object {
        const val SECOND_MS = 1_000L
        const val FLASH_MS = 180L
        val PHOTO_SIZE = Size(1600, 1200)
        const val JPEG_QUALITY = 90
    }
}
