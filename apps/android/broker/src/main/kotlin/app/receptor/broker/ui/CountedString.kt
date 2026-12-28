package app.receptor.broker.ui

import android.content.res.Resources
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

@StringRes
fun toCountedStringId(@StringRes one: Int, @StringRes other: Int, count: Int): Int = if (count == 1) one else other

fun Resources.getCountedString(@StringRes one: Int, @StringRes other: Int, count: Int, vararg formatArgs: Any): String =
    getString(toCountedStringId(one, other, count), *formatArgs)

@Composable
fun countedStringResource(@StringRes one: Int, @StringRes other: Int, count: Int, vararg formatArgs: Any): String =
    stringResource(toCountedStringId(one, other, count), *formatArgs)
