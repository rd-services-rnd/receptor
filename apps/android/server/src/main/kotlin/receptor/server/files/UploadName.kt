package receptor.server.files

internal class UploadName private constructor(val value: String) {
    companion object {
        fun parse(raw: String?): UploadName = UploadName(safeName(raw))

        fun buildCandidate(name: String, attempt: Int): String {
            if (attempt == 0) return name
            val dot = name.lastIndexOf('.')
            return if (dot > 0) "${name.substring(0, dot)}-$attempt${name.substring(dot)}" else "$name-$attempt"
        }
    }
}
