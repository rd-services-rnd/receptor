package app.receptor.broker.activity.items

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import receptor.core.abilities.AbilityId
import receptor.core.wire.FileReply
import java.io.File

internal enum class ActivityItemLook { FILE, PHOTO, VIDEO, CONTACT, EVENT }

internal sealed interface ActivityItemOpening {
    data class Viewer(val intent: Intent) : ActivityItemOpening
    data class LocalFile(val file: File, val mimeType: String) : ActivityItemOpening
    data class PickedPhoto(val uri: Uri, val name: String, val mimeType: String) : ActivityItemOpening
    data class SandboxFile(val sandbox: FileReply.Sandbox, val path: String, val mimeType: String) : ActivityItemOpening
}

internal sealed interface ActivityItemReading {
    val look: ActivityItemLook
    val isSharedVersionGone: Boolean get() = this is Missing || this is Found && isChanged

    data class Found(
        override val look: ActivityItemLook,
        val title: String,
        val detail: String,
        val opening: ActivityItemOpening?,
        val isChanged: Boolean = false,
        val picture: Bitmap? = null,
    ) : ActivityItemReading

    data class Missing(override val look: ActivityItemLook, val name: String? = null) : ActivityItemReading

    data class NotShared(override val look: ActivityItemLook, val name: String? = null) : ActivityItemReading

    data class Unreadable(override val look: ActivityItemLook, val name: String? = null) : ActivityItemReading

    data class AccessOff(override val look: ActivityItemLook, val ability: AbilityId) : ActivityItemReading
}
