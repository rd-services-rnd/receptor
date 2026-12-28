package receptor.core.sandbox

import receptor.core.files.ViewOutcome

object SandboxCallRules {
    fun takesAttach(call: SandboxCall): Boolean = call == SandboxCall.RUN

    fun takesBinder(call: SandboxCall): Boolean = call.takesBinder || takesAttach(call)

    fun requireRequestFits(json: String) =
        require(json.toByteArray(Charsets.UTF_8).size <= CodeSandboxLimits.REQUEST_MAX_BYTES) { "a Code request is too large" }

    fun admitsFrame(encoded: String): Boolean = encoded.toByteArray(Charsets.UTF_8).size <= CodeSandboxLimits.RUN_FRAME_MAX_BYTES

    fun admitsView(outcome: ViewOutcome, byteCount: Int): Boolean = when (outcome) {
        is ViewOutcome.Text -> byteCount <= CodeSandboxLimits.VIEW_TEXT_MAX_BYTES
        else -> byteCount <= CodeSandboxLimits.VIEW_MAX_BYTES
    }
}
