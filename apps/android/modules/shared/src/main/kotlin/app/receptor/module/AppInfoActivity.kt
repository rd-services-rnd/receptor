package app.receptor.module

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import receptor.core.catchAndRecordFailure

abstract class AppInfoActivity(private val recordFailure: (String) -> Unit) : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        recordFailure.catchAndRecordFailure("Could not open module settings") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
        finish()
    }
}
