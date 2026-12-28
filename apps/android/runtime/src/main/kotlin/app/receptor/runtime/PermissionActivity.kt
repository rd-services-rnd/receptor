package app.receptor.runtime

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import receptor.core.abilities.PermissionRefusals
import receptor.core.android.PermissionInput

class PermissionActivity : Activity() {
    private val packageUri: Uri get() = Uri.parse("package:$packageName")
    private var rationaleBefore: ArrayList<String> = arrayListOf()
    private var hasFailedToOpen = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            askAndroid()
            return
        }
        rationaleBefore = savedInstanceState.getStringArrayList(STATE_RATIONALE_BEFORE) ?: arrayListOf()
        if (savedInstanceState.getBoolean(STATE_FAILED_TO_OPEN)) showCouldNotOpen()
    }

    private fun askAndroid() {
        when (val input = PermissionInput.parse(intent.getStringArrayExtra(PermissionInput.EXTRA_PERMISSIONS).orEmpty().toList())) {
            PermissionInput.Finish -> finish()
            is PermissionInput.Request -> {
                rationaleBefore = ArrayList(input.permissions.filter(::shouldShowRequestPermissionRationale))
                requestPermissions(input.permissions.toTypedArray(), REQUEST_PERMISSIONS)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(STATE_RATIONALE_BEFORE, rationaleBefore)
        outState.putBoolean(STATE_FAILED_TO_OPEN, hasFailedToOpen)
    }

    private fun openAppInfo() {
        runCatching { startActivityForResult(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri), REQUEST_SETTINGS) }
            .onFailure {
                RuntimeLog.recordFailure("Could not open permission settings")
                showCouldNotOpen()
            }
    }

    private fun showCouldNotOpen() {
        hasFailedToOpen = true
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(R.string.runtime_settings_failed)
            .setPositiveButton(R.string.runtime_try_again) { _, _ ->
                hasFailedToOpen = false
                askAndroid()
            }
            .setNegativeButton(R.string.runtime_close) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        finish()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val refused = permissions.zip(grantResults.toList()).filter { (_, result) -> result != PackageManager.PERMISSION_GRANTED }.map { it.first }.toSet()
        val rationaleAfter = refused.filter(::shouldShowRequestPermissionRationale).toSet()
        if (PermissionRefusals.build(refused, rationaleBefore.toSet(), rationaleAfter).isSilent) openAppInfo() else finish()
    }

    companion object {
        private const val STATE_RATIONALE_BEFORE = "rationale_before"
        private const val STATE_FAILED_TO_OPEN = "failed_to_open"
        private const val REQUEST_PERMISSIONS = 1
        const val REQUEST_SETTINGS = 2
    }
}
