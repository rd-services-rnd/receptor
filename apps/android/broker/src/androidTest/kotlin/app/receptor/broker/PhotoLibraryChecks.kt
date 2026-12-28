package app.receptor.broker

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore.MediaColumns
import app.receptor.broker.phone.PhotoLibrary
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.Exit
import receptor.core.ReceptorJson
import receptor.core.cli.Caller
import receptor.core.cli.CommandRegistry
import receptor.core.cli.Gate
import receptor.core.cli.PhotosSave
import receptor.core.files.AppDataDirs
import receptor.core.files.AppFolders
import receptor.core.files.FrontHome
import receptor.core.files.PathKind
import java.io.File

internal object PhotoLibraryChecks {
    suspend fun verify(app: BrokerApp) {
        check(app.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_DENIED)
        val caller = Caller(app.ids.short(), "Test", "")
        val home = File(app.filesDir, FrontHome.parse(caller.connectionId).home)
        check(home.mkdirs())
        val file = File(home, "picture.mp4")
        val folders = AppFolders(AppDataDirs { app.dataDir.path })
        val commands = CommandRegistry({}, Gate { null }).apply {
            add(PhotosSave({ app.audit }, { folders }, { null }, PhotoLibrary(app)::save))
        }
        val io = RecordingIo(mapOf(file.path to PathKind.FILE), home.path)
        suspend fun save() = commands.dispatch(listOf("photos", "save", "~/picture.mp4", "--json"), caller, io)
        try {
            file.writeText("not media")
            check(save() == Exit.FAILED)
            file.outputStream().use { check(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)) }
            check(save() == Exit.OK)
            val row = ReceptorJson.parseToJsonElement(io.stdout.toString()).jsonObject
            val uri = Uri.parse(row.getValue("uri").jsonPrimitive.content)
            val resolver = app.contentResolver
            try {
                check(row.getValue("mimeType").jsonPrimitive.content == "image/png")
                check(row.getValue("name").jsonPrimitive.content.endsWith(".png"))
                check(row.getValue("sizeBytes").jsonPrimitive.content.toLong() == file.length())
                check(resolver.openInputStream(uri)!!.use { it.readBytes() }.contentEquals(file.readBytes()))
                resolver.query(uri, arrayOf(MediaColumns.IS_PENDING, MediaColumns.RELATIVE_PATH), null, null, null)!!.use {
                    check(it.moveToFirst() && it.getInt(0) == 0 && it.getString(1) == "Pictures/Receptor/")
                }
            } finally {
                check(resolver.delete(uri, null, null) == 1)
            }
        } finally {
            file.delete()
            home.delete()
        }
    }
}
