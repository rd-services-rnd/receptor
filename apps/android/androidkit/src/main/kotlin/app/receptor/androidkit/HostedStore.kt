package app.receptor.androidkit

import android.content.Context
import android.content.SharedPreferences
import receptor.core.gateway.HostedEnrolment
import receptor.core.gateway.HostedEnrolmentStore
import receptor.core.prefs.StoredKey.Fixed
import receptor.core.prefs.StoredKey.Store
import receptor.core.wire.HostedGiveUpReport

class HostedStore(context: Context) : HostedEnrolmentStore {
    private val prefs = context.getSharedPreferences(Store.HOSTED.value, Context.MODE_PRIVATE)

    override fun load(): HostedEnrolment? {
        val control = prefs.getString(Fixed.CONTROL.value, null) ?: return null
        val id = prefs.getString(Fixed.ID.value, null) ?: return null
        val secret = prefs.getString(Fixed.SECRET.value, null) ?: return null
        val host = prefs.getString(Fixed.HOST.value, null) ?: return null
        return HostedEnrolment(control, id, secret, host)
    }

    override fun save(e: HostedEnrolment?) {
        val edit = prefs.edit()
        if (e == null) edit.removeEnrolment()
        else edit.putString(Fixed.CONTROL.value, e.control).putString(Fixed.ID.value, e.id).putString(Fixed.SECRET.value, e.secret).putString(Fixed.HOST.value, e.host)
        edit.apply()
    }

    override fun loadGiveUp(): HostedGiveUpReport? = HostedGiveUpReport.parseStored(prefs.getString(Fixed.GIVE_UP.value, null))

    override fun forgetEnrolment(report: HostedGiveUpReport) {
        prefs.edit().removeEnrolment().putString(Fixed.GIVE_UP.value, report.toStored()).commit()
    }

    override fun saveGiveUp(report: HostedGiveUpReport) {
        prefs.edit().putString(Fixed.GIVE_UP.value, report.toStored()).commit()
    }

    override fun deleteGiveUp() {
        prefs.edit().remove(Fixed.GIVE_UP.value).apply()
    }

    private fun SharedPreferences.Editor.removeEnrolment(): SharedPreferences.Editor =
        remove(Fixed.CONTROL.value).remove(Fixed.ID.value).remove(Fixed.SECRET.value).remove(Fixed.HOST.value)
}
