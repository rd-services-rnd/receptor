package receptor.core.auth

import kotlinx.serialization.json.JsonObject
import receptor.core.ReceptorJson

sealed interface ClientMetadataBody {
    class Document(val metadata: JsonObject) : ClientMetadataBody
    data object Invalid : ClientMetadataBody

    companion object {
        fun parse(body: String, recordInputFailure: (String) -> Unit): ClientMetadataBody {
            val value = try {
                ReceptorJson.parseToJsonElement(body)
            } catch (e: Exception) {
                recordInputFailure("Invalid OAuth client metadata JSON")
                return Invalid
            }
            return if (value is JsonObject) Document(value) else Invalid
        }
    }
}
