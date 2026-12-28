package app.receptor.broker

import android.content.Intent
import app.receptor.broker.apps.buildActivityIntent
import app.receptor.broker.ui.screens.module.buildModuleSettingsIntent
import receptor.core.cli.AppIntentInput
import receptor.core.cli.Args
import receptor.core.cli.Opt

internal object ActivityIntentChecks {
    private fun build(args: Args): Intent = buildActivityIntent(AppIntentInput.parse(args) {})

    fun verify() {
        val settings = buildModuleSettingsIntent("chosen", "chosen.Settings")
        check(settings.action == null) { "A module's settings row asked for its setup page" }
        check(settings.component?.className == "chosen.Settings")
        val options = listOf("action", "data", "type", "package", "component", "category", "extra").map { Opt(it, "VALUE", "") }
        val defaults = build(Args.parse(emptyList(), options))
        check(defaults.action == Intent.ACTION_VIEW)
        check(defaults.data == null && defaults.type == null && defaults.`package` == null && defaults.component == null)
        for (values in listOf(emptyList(), listOf("--data=bad uri%"), listOf("--type=text/plain"), listOf("--data=bad uri%", "--type=text/plain"))) {
            val intent = build(Args.parse(values + listOf("--action=", "--package=chosen", "--component=chosen/.Main", "--category=first", "--category=first", "--category=second", "--extra==", "--extra=key=a=b", "--extra=key=last"), options))
            check(intent.action == "")
            check(intent.dataString == if (values.any { it.startsWith("--data=") }) "bad uri%" else null)
            check(intent.type == if (values.any { it.startsWith("--type=") }) "text/plain" else null)
            check(intent.`package` == "chosen")
            check(intent.component?.packageName == "chosen" && intent.component?.className == "chosen.Main")
            check(intent.categories == setOf("first", "second"))
            check(intent.getStringExtra("") == "" && intent.getStringExtra("key") == "last")
        }
    }
}
