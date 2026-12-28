package app.receptor.broker.shared

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import app.receptor.androidkit.defaultNetworkSignals
import app.receptor.broker.BrokerLog
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.OptionalModuleApi
import com.google.android.gms.common.moduleinstall.InstallStatusListener
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.android.gms.common.moduleinstall.ModuleInstallStatusUpdate.InstallState
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKit
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeler
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import receptor.core.Clock
import receptor.core.shared.AccessiblePhoto
import receptor.core.shared.PhotoLabel
import receptor.core.shared.PhotoSearchAvailability
import receptor.core.shared.PhotoSearchAvailability.FAILED
import receptor.core.shared.PhotoSearchAvailability.PREPARING
import receptor.core.shared.PhotoSearchAvailability.READY
import receptor.core.shared.PhotoSearchAvailability.UNAVAILABLE
import receptor.core.shared.PhotoSearchSwitch
import receptor.core.shared.PhotoSubjects
import java.time.ZoneId
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class PhotoAnalysis(
    val width: Int,
    val height: Int,
    val takenAtMs: Long?,
    val labels: List<PhotoLabel>?,
    val recognizedText: String?,
)

internal sealed interface PhotoAnalysisOutcome {
    data class Success(val analysis: PhotoAnalysis) : PhotoAnalysisOutcome
    data object PermanentFailure : PhotoAnalysisOutcome
    data object TemporaryFailure : PhotoAnalysisOutcome
}

private val MODEL_RETRY_DELAYS_MS = listOf(5, 15, 60, 6 * 60).map { it * 60_000L }

internal fun getModelRetryDelayMs(failureCount: Int): Long =
    MODEL_RETRY_DELAYS_MS[(failureCount - 1).coerceIn(MODEL_RETRY_DELAYS_MS.indices)]

internal fun isPermanentMlKitError(errorCode: Int): Boolean = errorCode == MlKitException.INVALID_ARGUMENT

internal interface PhotoAnalyzer {
    val labellerVersion: Int
    val textVersion: Int
    fun getAvailability(switch: PhotoSearchSwitch, isEnabled: Boolean): PhotoSearchAvailability = READY
    fun prepare(switch: PhotoSearchSwitch, forceRetry: Boolean = false) {}
    suspend fun ensureReady(switch: PhotoSearchSwitch): PhotoSearchAvailability = getAvailability(switch, isEnabled = true)
    fun resetSwitch(switch: PhotoSearchSwitch) {}
    suspend fun analyze(
        photo: AccessiblePhoto,
        needLabels: Boolean,
        needText: Boolean,
        timeoutMs: Long = OPEN_TIMEOUT_MS,
    ): PhotoAnalysisOutcome
    fun close()
}

internal class MlKitPhotoAnalyzer(
    private val appContext: Context,
    private val loader: PhotoImageLoader,
    private val getZone: () -> ZoneId,
    private val clock: Clock,
    private val scope: CoroutineScope,
    private val isEnabled: (PhotoSearchSwitch) -> Boolean,
    private val onAvailabilityChanged: (PhotoSearchAvailability) -> Unit = {},
) : PhotoAnalyzer {
    override val labellerVersion = 1
    override val textVersion = 1

    private class Model(
        val availability: PhotoSearchAvailability,
        val lastAttemptMs: Long,
        val isInstalling: Boolean = false,
        val failureCount: Int = 0,
    ) {
        var unregister: (() -> Unit)? = null
    }

    private val stateLock = Any()
    private val models = mutableMapOf<PhotoSearchSwitch, Model>()

    private fun hasPlayServices() = BrokerLog.catchAndRecordFailure("Photo search availability check failed") {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(appContext) == ConnectionResult.SUCCESS
    }.getOrDefault(false)

    override fun getAvailability(switch: PhotoSearchSwitch, isEnabled: Boolean): PhotoSearchAvailability {
        if (!hasPlayServices()) return UNAVAILABLE
        if (!isEnabled) return READY
        return synchronized(stateLock) { models[switch]?.availability?.takeUnless { it == UNAVAILABLE } ?: PREPARING }
    }

    private fun replaceModel(switch: PhotoSearchSwitch, model: Model?) {
        val previous = models.remove(switch)
        if (model != null) models[switch] = model
        previous?.unregister?.let { BrokerLog.runOrLetRecorderHandleFailure(UNREGISTER_FAILURE, it) }
    }

    override fun resetSwitch(switch: PhotoSearchSwitch) = synchronized(stateLock) { replaceModel(switch, null) }

    private fun finish(switch: PhotoSearchSwitch, expected: Model?, availability: PhotoSearchAvailability) {
        synchronized(stateLock) {
            if (models[switch] !== expected || expected?.availability == availability) return
            val previousFailures = expected?.failureCount ?: 0
            val model = Model(availability, clock.now(), failureCount = if (availability == FAILED) previousFailures + 1 else 0)
            replaceModel(switch, model)
            if (availability == FAILED) scheduleRetry(switch, model)
        }
        onAvailabilityChanged(availability)
    }

    private fun isOnline(): Boolean {
        val manager = appContext.getSystemService(ConnectivityManager::class.java)
        return manager.getNetworkCapabilities(manager.activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }

    private fun scheduleRetry(switch: PhotoSearchSwitch, model: Model) {
        val wasOnline = isOnline()
        val retry = scope.launch(Dispatchers.IO) {
            if (wasOnline) delay(getModelRetryDelayMs(model.failureCount))
            defaultNetworkSignals(appContext, BrokerLog::recordFailure).first { isOnline() }
            if (synchronized(stateLock) { models[switch] === model }) prepare(switch, forceRetry = true)
        }
        model.unregister = { retry.cancel() }
    }

    private fun getApi(switch: PhotoSearchSwitch): OptionalModuleApi {
        initialize(appContext)
        return when (switch) {
            PhotoSearchSwitch.SUBJECT -> getLabeler()
            PhotoSearchSwitch.TEXT -> getTextRecognizer()
        }
    }

    override fun prepare(switch: PhotoSearchSwitch, forceRetry: Boolean) {
        val previous = synchronized(stateLock) { models[switch] }
        if (!hasPlayServices()) return finish(switch, previous, UNAVAILABLE)
        if (previous?.availability == READY || previous?.isInstalling == true) return
        if (previous?.availability == FAILED && !forceRetry && clock.now() - previous.lastAttemptMs < RETRY_COOLDOWN_MS) return
        val attempt = Model(PREPARING, clock.now(), isInstalling = true, failureCount = previous?.failureCount ?: 0)
        synchronized(stateLock) {
            if (models[switch] !== previous || !isEnabled(switch)) return
            replaceModel(switch, attempt)
        }
        onAvailabilityChanged(PREPARING)
        scope.launch(Dispatchers.IO) {
            BrokerLog.catchAndRecordFailureRethrowingCancellation(INSTALL_FAILURE) {
                if (!hasPlayServices()) {
                    finish(switch, attempt, UNAVAILABLE)
                    return@launch
                }
                val api = synchronized(stateLock) {
                    if (models[switch] !== attempt || !isEnabled(switch)) return@launch
                    getApi(switch)
                }
                val client = ModuleInstall.getClient(appContext)
                if (client.areModulesAvailable(api).awaitResult().areModulesAvailable()) {
                    finish(switch, attempt, READY)
                    return@launch
                }
                if (!hasPlayServices()) {
                    finish(switch, attempt, UNAVAILABLE)
                    return@launch
                }
                if (!isOnline()) {
                    finish(switch, attempt, FAILED)
                    return@launch
                }
                val listener = InstallStatusListener { update ->
                    when (update.installState) {
                        InstallState.STATE_COMPLETED -> finish(switch, attempt, READY)
                        InstallState.STATE_FAILED, InstallState.STATE_CANCELED -> {
                            BrokerLog.recordFailure(INSTALL_FAILURE)
                            finish(switch, attempt, FAILED)
                        }
                    }
                }
                val request = ModuleInstallRequest.newBuilder().addApi(api).setListener(listener).build()
                val task = synchronized(stateLock) {
                    if (models[switch] !== attempt || !isEnabled(switch)) return@launch
                    attempt.unregister = {
                        client.unregisterListener(listener).addOnFailureListener { BrokerLog.recordFailure(UNREGISTER_FAILURE) }
                    }
                    client.installModules(request)
                }
                if (task.awaitResult().areModulesAlreadyInstalled()) finish(switch, attempt, READY)
            }.onFailure { finish(switch, attempt, FAILED) }
        }
    }

    override suspend fun ensureReady(switch: PhotoSearchSwitch): PhotoSearchAvailability = withContext(Dispatchers.IO) {
        val previous = synchronized(stateLock) { models[switch] }
        if (!hasPlayServices()) {
            finish(switch, previous, UNAVAILABLE)
            return@withContext UNAVAILABLE
        }
        if (previous?.availability == READY) return@withContext READY
        val available = BrokerLog.catchAndRecordFailureRethrowingCancellation("Photo search model check failed") {
            val api = synchronized(stateLock) {
                if (!isEnabled(switch)) return@withContext READY
                getApi(switch)
            }
            ModuleInstall.getClient(appContext).areModulesAvailable(api).awaitResult().areModulesAvailable()
        }.getOrDefault(false)
        if (available) finish(switch, previous, READY)
        else if (!isOnline()) finish(switch, previous, FAILED)
        else if (synchronized(stateLock) { models[switch] === previous }) prepare(switch)
        getAvailability(switch, isEnabled = true)
    }

    private val clientLock = Any()
    private var labeler: ImageLabeler? = null
    private var textRecognizer: TextRecognizer? = null

    private fun getLabeler(): ImageLabeler = synchronized(clientLock) {
        labeler ?: ImageLabeling.getClient(
            ImageLabelerOptions.Builder().setConfidenceThreshold(PhotoSubjects.DEFAULT_MIN_CONFIDENCE).build(),
        ).also { labeler = it }
    }

    private fun getTextRecognizer(): TextRecognizer = synchronized(clientLock) {
        textRecognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also { textRecognizer = it }
    }

    private suspend inline fun decode(uri: Uri, maxPx: Int, timeoutMs: Long, onFailure: (PhotoAnalysisOutcome) -> Nothing): DecodedPhoto =
        when (val result = loader.decodeBounded(uri, maxPx, timeoutMs)) {
            is PhotoDecodeResult.Decoded -> result.photo
            PhotoDecodeResult.PermanentFailure -> onFailure(PhotoAnalysisOutcome.PermanentFailure)
            PhotoDecodeResult.TemporaryFailure -> onFailure(PhotoAnalysisOutcome.TemporaryFailure)
        }

    override suspend fun analyze(photo: AccessiblePhoto, needLabels: Boolean, needText: Boolean, timeoutMs: Long): PhotoAnalysisOutcome {
        require(needLabels || needText)
        val deadlineMs = clock.now() + timeoutMs
        fun timeLeftMs() = maxOf(1L, deadlineMs - clock.now())
        if (!hasPlayServices()) return PhotoAnalysisOutcome.TemporaryFailure
        return withContext(Dispatchers.IO) {
            BrokerLog.catchAndRecordFailureRethrowingCancellation<PhotoAnalysisOutcome>("Photo analysis failed") analysis@ {
                val uri = Uri.parse(photo.uri)
                var width = photo.width
                var height = photo.height
                suspend fun <T> process(switch: PhotoSearchSwitch, decoded: DecodedPhoto, start: (InputImage) -> Task<T>): T {
                    width = decoded.originalWidth
                    height = decoded.originalHeight
                    val model = synchronized(stateLock) { models[switch] }
                    val prepared = PhotoImageLoader.padToMinimum(decoded.bitmap)
                    var task: Task<T>? = null
                    try {
                        ensureActive()
                        task = synchronized(stateLock) {
                            check(isEnabled(switch) && models[switch] === model && model?.availability == READY)
                            start(InputImage.fromBitmap(prepared, 0))
                        }
                        return task.awaitResult()
                    } catch (failure: MlKitException) {
                        if (failure.errorCode == MlKitException.UNAVAILABLE) {
                            finish(switch, model, if (hasPlayServices()) PREPARING else UNAVAILABLE)
                        }
                        throw failure
                    } finally {
                        if (task == null || task.isComplete) prepared.recycle()
                        else task.addOnCompleteListener { prepared.recycle() }
                    }
                }
                val labels = if (needLabels) {
                    ensureActive()
                    if (clock.now() >= deadlineMs) return@analysis PhotoAnalysisOutcome.TemporaryFailure
                    val decoded = decode(uri, PhotoImageLoader.LABEL_MAX_PX, timeLeftMs()) { return@analysis it }
                    process(PhotoSearchSwitch.SUBJECT, decoded) { getLabeler().process(it) }.map { PhotoLabel(it.text, it.confidence) }
                } else null
                val text = if (needText) {
                    ensureActive()
                    if (clock.now() >= deadlineMs) return@analysis PhotoAnalysisOutcome.TemporaryFailure
                    val decoded = decode(uri, PhotoImageLoader.TEXT_MAX_PX, timeLeftMs()) { return@analysis it }
                    process(PhotoSearchSwitch.TEXT, decoded) { getTextRecognizer().process(it) }.text
                } else null
                val takenAtMs = photo.takenAtMs ?: run {
                    if (clock.now() >= deadlineMs) return@analysis PhotoAnalysisOutcome.TemporaryFailure
                    loader.readTakenAtMs(uri, photo.modifiedMs, getZone(), timeLeftMs())
                }
                PhotoAnalysisOutcome.Success(PhotoAnalysis(width, height, takenAtMs, labels, text))
            }.getOrElse { failure ->
                if (failure is MlKitException && isPermanentMlKitError(failure.errorCode)) {
                    BrokerLog.recordEvent("Photo rejected by analyzer")
                    PhotoAnalysisOutcome.PermanentFailure
                } else PhotoAnalysisOutcome.TemporaryFailure
            }
        }
    }

    private suspend fun <T> Task<T>.awaitResult(): T = suspendCancellableCoroutine { waiting ->
        addOnCompleteListener { task ->
            when {
                task.isSuccessful -> waiting.resume(task.result)
                task.isCanceled -> waiting.resumeWithException(IllegalStateException("Photo task cancelled"))
                else -> waiting.resumeWithException(checkNotNull(task.exception))
            }
        }
    }

    override fun close() {
        synchronized(clientLock) {
            val clients = listOfNotNull(labeler, textRecognizer)
            labeler = null
            textRecognizer = null
            clients.forEach { client ->
                BrokerLog.runOrLetRecorderHandleFailure("Photo analyzer could not be closed") { client.close() }
            }
        }
    }

    private companion object {
        const val RETRY_COOLDOWN_MS = 15 * 60_000L
        const val INSTALL_FAILURE = "Photo search model install failed"
        const val UNREGISTER_FAILURE = "Photo search listener removal failed"
        val initLock = Any()
        var initialized = false

        fun initialize(context: Context) = synchronized(initLock) {
            if (!initialized) {
                try {
                    MlKit.initialize(context)
                } catch (failure: IllegalStateException) {
                    BrokerLog.recordEvent("ML Kit already initialized")
                }
                initialized = true
            }
        }
    }
}
