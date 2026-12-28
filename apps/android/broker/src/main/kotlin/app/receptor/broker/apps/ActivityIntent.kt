package app.receptor.broker.apps

import android.content.Intent
import android.net.Uri
import receptor.core.cli.AppIntentInput

internal fun buildActivityIntent(input: AppIntentInput): Intent = Intent(input.action).apply {
    val data = input.data?.let(Uri::parse)
    val type = input.mimeType
    when {
        data != null && type != null -> setDataAndType(data, type)
        data != null -> setData(data)
        type != null -> setType(type)
    }
    input.packageName?.let(::setPackage)
    when (val component = input.component.getOrThrow()) {
        AppIntentInput.Component.Default -> Unit
        is AppIntentInput.Component.Explicit -> setClassName(component.packageName, component.className)
    }
    input.categories.forEach(::addCategory)
    input.extras.getOrThrow().forEach { putExtra(it.key, it.value) }
}
