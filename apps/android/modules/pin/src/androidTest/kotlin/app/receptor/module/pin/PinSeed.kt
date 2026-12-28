package app.receptor.module.pin

import app.receptor.uikit.apps.AppChoice
import android.content.Context
import receptor.core.ReceptorJson
import receptor.core.modules.pin.PinTarget

internal object PinSeed {
    const val INSTALLED_APP = "com.android.deskclock"
    private const val SEALED = "not a real seal"
    private const val MISSING_APP = "com.example.notes"

    fun clear(context: Context) = write(context, emptyMap())

    fun save(context: Context) = write(
        context,
        mapOf(
            PinTarget.LOCK_SCREEN to PinRecord("Lock screen", SEALED),
            INSTALLED_APP to PinRecord("Clock", SEALED, ask = true),
            MISSING_APP to PinRecord("Work notes", SEALED, ask = false),
        ),
    )

    fun saveUnreadable(context: Context) = writeText(context, mapOf(INSTALLED_APP to "not a record"))

    val apps = listOf(
        AppChoice("com.android.calendar", "Calendar"),
        AppChoice("com.android.camera2", "Camera"),
        AppChoice(INSTALLED_APP, "Clock"),
        AppChoice("com.example.work.clock", "Clock"),
        AppChoice("com.android.contacts", "Contacts"),
    )

    val fullList = PinList(
        lockScreen = SavedPinState.None,
        apps = listOf(
            AppPinRow(INSTALLED_APP, "Clock", SavedPinState.Saved(PinRecord("Family tablet", SEALED))),
            AppPinRow(MISSING_APP, "Example Notes", SavedPinState.Unreadable),
        ),
        otherApps = apps,
        hasRoom = false,
    )

    private fun write(context: Context, records: Map<String, PinRecord>) =
        writeText(context, records.mapValues { ReceptorJson.encodeToString(PinRecord.serializer(), it.value) })

    private fun writeText(context: Context, records: Map<String, String>) {
        val edit = context.getSharedPreferences("pins", Context.MODE_PRIVATE).edit().clear()
        records.forEach { (target, text) -> edit.putString(target, text) }
        check(edit.commit()) { "Could not save the PIN records" }
    }
}
