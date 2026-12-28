package receptor.core.wire

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.jsonObject
import receptor.core.ReceptorJson
import receptor.core.sandbox.CodeSandboxLimits

@Serializable
data class CodeCommandHello(
    val v: Int,
    val op: String,
    val argv: List<String>,
    val cwd: String? = null,
) {
    fun toJson(): String = ReceptorJson.encodeToString(serializer(), this)

    companion object {
        val CALLER_IDENTITY_FIELDS = setOf("grant", "home", "call", "check_local")

        fun parse(line: String): CodeCommandHello {
            require(line.toByteArray(Charsets.UTF_8).size <= CodeSandboxLimits.RUN_FRAME_MAX_BYTES) {
                "a Code command line is too large"
            }
            val fields = ReceptorJson.parseToJsonElement(line).jsonObject
            require(CALLER_IDENTITY_FIELDS.none { it in fields }) {
                "a Code command hello never says who is calling"
            }
            val hello = ReceptorJson.decodeFromString(serializer(), line)
            require(hello.v == Wire.VERSION) { "unsupported Code command hello version" }
            require(hello.op == Wire.OP_COMMAND) { "unsupported Code command hello op" }
            return hello
        }
    }
}
