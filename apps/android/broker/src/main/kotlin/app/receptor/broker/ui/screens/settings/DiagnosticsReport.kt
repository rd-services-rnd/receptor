package app.receptor.broker.ui.screens.settings

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.os.Build
import app.receptor.broker.apps.toOpenedFileUri
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.R
import app.receptor.broker.apps.openIntent
import app.receptor.uikit.page.Tone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import receptor.core.history.HistoryEvent
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import app.receptor.uikit.R as KitR

private const val REPORTS = "reports"
private const val MIME_TYPE = "text/plain"
private val FILE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm", Locale.ROOT)

internal fun buildReportLines(
    checks: List<Check>,
    history: List<HistoryEvent>,
    title: String,
    format: (Check) -> String,
) = buildString {
    checks.forEach { appendLine(format(it)) }
    appendLine(title)
    history.forEach { appendLine(it.toRow()) }
}

internal fun toReportFileName(madeAt: LocalDateTime): String = "Receptor report ${FILE_TIME.format(madeAt)}.txt"

@Synchronized
internal fun writeOnlyReport(folder: File, name: String, text: String): File {
    if (!folder.deleteRecursively() || !folder.mkdirs()) throw IOException("No folder for the report")
    return Files.createTempDirectory(folder.toPath(), "share").resolve(name).toFile().apply { writeText(text) }
}

internal suspend fun shareReport(app: BrokerApp, context: Context, checks: List<Check>): Boolean {
    val send = BrokerLog.catchAndRecordFailureRethrowingCancellation("Report not made") {
        withContext(Dispatchers.IO) {
            val file = writeOnlyReport(File(app.cacheDir, REPORTS), toReportFileName(LocalDateTime.now()), buildReport(app, context, checks))
            buildSendIntent(app, file)
        }
    }.getOrNull() ?: return false
    return openIntent(context, Intent.createChooser(send, null))
}

private fun buildSendIntent(app: BrokerApp, file: File): Intent {
    val uri = toOpenedFileUri(app, file)
    return Intent(Intent.ACTION_SEND)
        .setType(MIME_TYPE)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply { clipData = ClipData.newRawUri(file.name, uri) }
}

private fun buildReport(app: BrokerApp, context: Context, checks: List<Check>) = buildString {
    appendLine(versionLine(context, context.getString(R.string.settings_receptor), context.packageName))
    appendLine(context.getString(R.string.settings_report_android, Build.VERSION.RELEASE, Build.VERSION.SDK_INT.toString(), Build.MANUFACTURER, Build.MODEL))
    appendLine(context.getString(if (app.access.isPaused()) R.string.settings_report_paused else R.string.settings_report_on))
    append(buildReportLines(checks, app.connectionHistory.events.value, context.getString(R.string.connection_history_title)) {
        val status = when (it.tone) {
            Tone.Ok -> R.string.settings_report_ok
            Tone.Ask -> KitR.string.settings_report_attention
            Tone.Danger -> KitR.string.settings_report_problem
        }
        context.getString(R.string.settings_report_check, context.getString(status), it.text)
    })
}
