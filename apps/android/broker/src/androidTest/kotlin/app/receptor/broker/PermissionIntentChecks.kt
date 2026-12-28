package app.receptor.broker

import android.content.Intent
import receptor.core.android.PermissionInput

object PermissionIntentChecks {
    fun verify(): Int {
        val requests = listOf(emptyList(), listOf(""), listOf("permission", "permission", " other "))
        for (permissions in requests) {
            val intent = Intent().putExtra(PermissionInput.EXTRA_PERMISSIONS, permissions.toTypedArray())
            val input = PermissionInput.parse(intent.getStringArrayExtra(PermissionInput.EXTRA_PERMISSIONS).orEmpty().toList())
            if (permissions.isEmpty()) check(input == PermissionInput.Finish)
            else check(input is PermissionInput.Request && input.permissions == permissions)
        }
        return requests.size
    }
}
