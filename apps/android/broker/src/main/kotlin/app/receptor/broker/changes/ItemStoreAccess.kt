package app.receptor.broker.changes

import android.Manifest
import android.content.ContentResolver
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.text.format.DateFormat
import app.receptor.broker.BrokerApp
import app.receptor.broker.BrokerLog
import app.receptor.broker.risk.requirePermission
import receptor.core.changes.ItemTimeText
import receptor.core.cli.CommandFailure
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import java.time.ZoneId
import java.util.Locale

internal data class ItemAccessPart(val permission: String, val label: String)

internal enum class ItemStoreAccess(private val noun: String, private val readPart: ItemAccessPart, private val changePart: ItemAccessPart) {
    CONTACTS("contacts", ItemAccessPart(Manifest.permission.READ_CONTACTS, "Contacts"), ItemAccessPart(Manifest.permission.WRITE_CONTACTS, "Change contacts")),
    CALENDAR("calendar events", ItemAccessPart(Manifest.permission.READ_CALENDAR, "Calendar"), ItemAccessPart(Manifest.permission.WRITE_CALENDAR, "Change events")),
    ;

    fun requireReadable(app: BrokerApp) = requirePermission(app, readPart.permission, noun)

    fun requireChangeable(app: BrokerApp) {
        val missing = listOf(readPart, changePart).filter { app.checkSelfPermission(it.permission) != PackageManager.PERMISSION_GRANTED }.map { it.label }
        if (missing.isEmpty()) return
        throw Reasons.fail(
            Reason.ABILITY_OFF, "Receptor isn't allowed to change $noun on this phone yet.",
            "${app.prefs.ownerName.replaceFirstChar(Char::uppercase)} can allow ${missing.joinToString(" and ")} in Receptor, under Abilities, Contacts and calendar, Android's access.",
        )
    }
}

internal fun <T> writeOrRefuse(event: String, write: () -> T): T = BrokerLog.catchAndRecordFailure(event, write).getOrElse {
    throw it as? CommandFailure ?: Reasons.fail(Reason.FAILED, "Android didn't save the change.")
}

internal fun <T> ContentResolver.listRows(uri: Uri, columns: List<String>, where: String?, args: List<Any>, read: (Cursor) -> T): List<T> =
    query(uri, columns.toTypedArray(), where, args.map { it.toString() }.toTypedArray(), null)?.use { cursor ->
        buildList { while (cursor.moveToNext()) add(read(cursor)) }
    }.orEmpty()

internal fun Cursor.getText(column: String): String = getString(getColumnIndexOrThrow(column)).orEmpty()

internal fun Cursor.findText(column: String): String? = getString(getColumnIndexOrThrow(column))

internal fun Cursor.findLong(column: String): Long? = getColumnIndexOrThrow(column).let { if (isNull(it)) null else getLong(it) }

internal fun Cursor.getFlag(column: String): Boolean = findLong(column) == 1L

internal fun readItemTimeText(app: BrokerApp) = ItemTimeText(ZoneId.systemDefault(), Locale.getDefault(), DateFormat.is24HourFormat(app))
