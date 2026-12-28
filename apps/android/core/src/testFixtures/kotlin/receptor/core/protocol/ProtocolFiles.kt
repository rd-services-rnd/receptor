package receptor.core.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import java.io.File

object ProtocolFiles {
    private const val FOLDER_PROPERTY = "receptor.protocol"

    fun getObject(fileName: String): JsonObject = ReceptorJson.parseToJsonElement(getFile(fileName).readText()).jsonObject

    private fun getFile(fileName: String): File {
        val folder = requireNotNull(System.getProperty(FOLDER_PROPERTY)) { "Run through Gradle: $FOLDER_PROPERTY is unset" }
        val file = File(folder, fileName)
        require(file.isFile) { "No protocol file $fileName in $folder" }
        return file
    }
}
