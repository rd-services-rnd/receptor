package receptor.core.modules

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import java.io.File

internal object ModuleExample {
    val json: String by lazy {
        val spec = File(checkNotNull(System.getProperty("receptor.moduleSpec"))).readText()
        val example = spec.substringAfter("### Example declaration")
        example.substringAfter("```json\n").substringBefore("\n```")
    }

    val fields: JsonObject get() = ReceptorJson.parseToJsonElement(json).jsonObject
}
