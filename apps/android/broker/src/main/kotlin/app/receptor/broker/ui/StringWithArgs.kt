package app.receptor.broker.ui

import android.content.Context
import android.content.res.Resources
import androidx.annotation.StringRes

fun Context.getStringWithArgs(@StringRes id: Int, args: List<Any>): String = getString(id, *args.toTypedArray())

fun Resources.getStringWithArgs(@StringRes id: Int, args: List<Any>): String = getString(id, *args.toTypedArray())
