package receptor.core.skills

import receptor.core.sha256Hex

class Guide private constructor(val topic: String, val description: String, val text: String, val size: Int) {
    val name = nameFor(topic)
    val uri = "skill://$name/SKILL.md"
    val digest = "sha256:" + sha256Hex(text)

    companion object {
        const val MAX_BYTES = 8192
        val general = listOf("basics", "errors")
        internal val topicPattern = Regex("[a-z][a-z0-9-]{0,31}")
        private val descriptionPattern = Regex("[A-Z][A-Za-z0-9 ,.-]{1,119}")
        private fun nameFor(topic: String) = "receptor-$topic"

        fun asset(topic: String): String {
            require(topicPattern.matches(topic))
            return "skills/${nameFor(topic)}/SKILL.md"
        }

        fun parse(topic: String, bytes: ByteArray): Guide {
            require(topicPattern.matches(topic) && bytes.size in 1..MAX_BYTES)
            val text = bytes.decodeToString(throwOnInvalidSequence = true)
            val lines = text.split('\n', limit = 5)
            require(lines.size == 5 && lines[0] == "---" && lines[1] == "name: ${nameFor(topic)}")
            val description = lines[2].removePrefix("description: ")
            require(lines[2].startsWith("description: ") && descriptionPattern.matches(description))
            require(lines[3] == "---" && lines[4].isNotBlank() && text.endsWith('\n') && '\u0000' !in text)
            return Guide(topic, description, text, bytes.size)
        }
    }
}
