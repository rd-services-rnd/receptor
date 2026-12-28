package app.receptor.module.pin

import android.content.Context
import android.content.SharedPreferences
import receptor.core.FailureRecorder
import receptor.core.ReceptorJson
import receptor.core.catchAndRecordFailure
import receptor.core.modules.pin.PinLimits
import receptor.core.modules.pin.PinReply
import receptor.core.modules.pin.PinTarget
import receptor.core.screen.SavedPin

internal class PinStore(
    private val preferences: SharedPreferences,
    private val seal: (String, SavedPin) -> String,
    private val unseal: (String, String) -> SavedPin,
    private val recordFailure: FailureRecorder,
) {
    constructor(context: Context) : this(
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE), PinSeal::seal, PinSeal::unseal, PinLog::recordFailure,
    )

    fun find(target: String): PinRecord? = (getState(target) as? SavedPinState.Saved)?.record

    fun getState(target: String): SavedPinState =
        recordFailure.catchAndRecordFailure("Could not read saved PIN metadata") { read(target) }.fold(
            onSuccess = { if (it == null) SavedPinState.None else SavedPinState.Saved(it) },
            onFailure = { SavedPinState.Unreadable },
        )

    private fun read(target: String): PinRecord? {
        require(PinTarget.isValid(target))
        return preferences.getString(target, null)?.let { ReceptorJson.decodeFromString(PinRecord.serializer(), it) }
    }

    fun hasRoom(): Boolean = listSavedTargets().size < PinLimits.MAX_SAVED_PINS

    fun hasRoomFor(target: String): Boolean = target in listSavedTargets() || hasRoom()

    private fun listSavedTargets(): Set<String> = preferences.all.keys.filterTo(HashSet(), PinTarget::isValid)

    fun listTargets(): List<String> = preferences.all.keys.filter(PinTarget::isApp).sorted()

    fun list(): List<PinReply.Listed.Entry> = listSavedTargets().sorted().mapNotNull { target ->
        find(target)?.let { PinReply.Listed.Entry(target, it.shouldAsk(target)) }
    }

    fun save(target: String, label: String, ask: Boolean, pin: SavedPin?) {
        require(PinTarget.isValid(target) && PinLimits.isLabelValid(label))
        synchronized(writes) {
            check(hasRoomFor(target))
            val sealed = if (pin == null) checkNotNull(read(target)).sealed else seal(target, pin)
            val value = encodeRecord(target, label, sealed, ask)
            check(preferences.edit().putString(target, value).commit())
        }
    }

    fun delete(target: String) {
        require(PinTarget.isValid(target))
        synchronized(writes) {
            check(preferences.edit().remove(target).commit())
        }
    }

    fun release(target: String, expected: PinRecord): SavedPin? = synchronized(writes) {
        val current = read(target) ?: return@synchronized null
        if (current.sealed != expected.sealed || current.label != expected.label || current.ask != expected.ask) return@synchronized null
        unseal(target, current.sealed)
    }

    private fun encodeRecord(target: String, label: String, sealed: String, ask: Boolean): String =
        ReceptorJson.encodeToString(PinRecord.serializer(), PinRecord(label, sealed, PinTarget.isApp(target) && ask))

    companion object {
        private const val FILE = "pins"
        private val writes = Any()
    }
}
