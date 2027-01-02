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
import receptor.core.policy.CameraSessions
import kotlinx.coroutines.CompletableDeferred
import androidx.compose.runtime.key
import receptor.core.cli.CamPhoto
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import java.io.ByteArrayOutputStream

class CaptureActivity : ComponentActivity() {
    private val requests get() = BrokerApp.of(this).camera
    private lateinit var session: CameraSessions.Session
    private var controller: LifecycleCameraController? = null
    private var preview by mutableStateOf<PreviewView?>(null)
    private val sound = MediaActionSound()
    private var lens: CamPhoto.Lens? = null
    private var seconds by mutableIntStateOf(0)
    private var count by mutableIntStateOf(0)
    private var flash by mutableStateOf(false)
    private var running = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getLongExtra(CameraRequests.SESSION_ID, 0)
        session = requests.sessions.claim(id) ?: return finish()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.setHideOverlayWindows(true)
        sound.load(MediaActionSound.SHUTTER_CLICK)
        setContent {
            BrokerTheme(dark = true) {
                val colours = ReceptorTheme.colors
                Box(Modifier.fillMaxSize().background(colours.bg).safeDrawingPadding()) {
                    preview?.let { view -> key(view) { AndroidView({ view }, Modifier.fillMaxSize()) } }
                    CapturePanel(session.sender, count, seconds, ::interrupt, Modifier.align(Alignment.BottomCenter))
                    if (flash) Box(Modifier.fillMaxSize().background(colours.text))
                }
            }
        }
        lifecycleScope.launch {
            session.ended.await()
            releaseCamera()
            finish()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!::session.isInitialized || isFinishing) return
        if (!hasFocus || isInMultiWindowMode) return interrupt()
        if (running) return
        running = true
        lifecycleScope.launch {
            BrokerApp.of(this@CaptureActivity).changes.collect { checkSession() }
        }
        lifecycleScope.launch {
            while (checkSession()) {
                if (preview?.let { it.previewStreamState.value == PreviewView.StreamState.STREAMING && !it.isShown } == true) interrupt()
                delay(SECOND_MS)
            }
        }
        lifecycleScope.launch {
            for (shot in session.shots) {
                if (!checkSession()) break
                try {
                    if (lens != shot.lens) openLens(shot.lens)
                    if (!canCapture()) break
                    countdown(shot)
                } catch (failure: RuntimeException) {
                    unavailable()
                    break
                }
            }
        }
    }

    private suspend fun openLens(next: CamPhoto.Lens) {
        releaseCamera()
        lens = next
        val camera = LifecycleCameraController(this)
        controller = camera
        camera.setEnabledUseCases(CameraController.IMAGE_CAPTURE)
        camera.imageCaptureResolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(ResolutionStrategy(PHOTO_SIZE, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
            .build()
        camera.cameraSelector = if (next == CamPhoto.Lens.FRONT) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        val view = PreviewView(this)
        val live = CompletableDeferred<Unit>()
        view.implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        view.controller = camera
        preview = view
        view.previewStreamState.observe(this) {
            if (it == PreviewView.StreamState.STREAMING) live.complete(Unit)
            else if (live.isCompleted) interrupt()
        }
        camera.bindToLifecycle(this)
        live.await()
    }

    private suspend fun countdown(shot: CameraSessions.Shot) {
        BrokerNotifications.showCamera(this, session.sender, shot.lens == CamPhoto.Lens.FRONT)
        for (remaining in COUNTDOWN_SECONDS downTo 1) {
            seconds = remaining
            delay(SECOND_MS)
            if (!canCapture()) return
        }
        seconds = 0
        controller?.takePicture(mainExecutor, callback(shot)) ?: interrupt()
        shot.result.join()
    }

    private fun callback(shot: CameraSessions.Shot) = object : ImageCapture.OnImageCapturedCallback() {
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
                    if (canCapture()) {
                        BrokerNotifications.clearCamera(this@CaptureActivity)
                        count++
                        shot.result.complete(photo)
                    }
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

    private fun checkSession(): Boolean {
        if (isFinishing || session.ended.isCompleted) return false
        if (!hasWindowFocus() || isInMultiWindowMode) {
            interrupt()
            return false
        }
        try {
            requests.checkAccess(session)
        } catch (failure: CommandFailure) {
            BrokerLog.recordFailure("Camera access changed")
            requests.sessions.end(session, failure)
            return false
        }
        return true
    }

    private fun canCapture(): Boolean {
        if (!checkSession()) return false
        val view = preview
        if (view == null || !view.isShown || view.previewStreamState.value != PreviewView.StreamState.STREAMING) {
            interrupt()
            return false
        }
        return true
    }

    private fun unavailable() {
        BrokerLog.recordFailure("Camera capture failed")
        requests.sessions.end(session, Reasons.fail(Reason.UNAVAILABLE, "Camera unavailable. Try the other lens."))
    }

    private fun interrupt() {
        if (::session.isInitialized) requests.sessions.end(session)
    }

    private fun releaseCamera() {
        preview?.previewStreamState?.removeObservers(this)
        preview?.controller = null
        controller?.unbind()
        controller = null
        BrokerNotifications.clearCamera(this)
    }

    override fun onPause() {
        interrupt()
        releaseCamera()
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onPause()
    }

    override fun onDestroy() {
        interrupt()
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
