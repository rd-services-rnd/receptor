package receptor.core.changes

import receptor.core.cli.Args
import receptor.core.cli.UsageException

enum class ContactLabel(val key: String) {
    MOBILE("mobile"),
    HOME("home"),
    WORK("work"),
    MAIN("main"),
    SCHOOL("school"),
    OTHER("other"),
}

data class ContactEntry(val label: ContactLabel, val value: String) {
    fun toValue() = ContactValue(label.key, value)

    companion object {
        private const val PHONE_MAX_CHARS = 64
        private const val EMAIL_MAX_CHARS = 254
        private const val MAX_ENTRIES = 20
        private val PHONE = Regex("""(?=(?:\D*\d){3})[+0-9 ()\-.*#,;]+""")
        private val EMAIL = Regex("""[^\s@]+@[^\s@]+""")
        private val EMAIL_LABELS = listOf(ContactLabel.HOME, ContactLabel.WORK, ContactLabel.SCHOOL, ContactLabel.OTHER)

        fun listPhones(args: Args, option: String): List<ContactEntry> = list(args, option) { text ->
            parse(text, option, ContactLabel.entries).also {
                if (it.value.length > PHONE_MAX_CHARS || !PHONE.matches(it.value)) throw UsageException("--$option needs a phone number, got '${it.value}'")
            }
        }

        fun listEmails(args: Args, option: String): List<ContactEntry> = list(args, option) { text ->
            parse(text, option, EMAIL_LABELS).also {
                if (it.value.length > EMAIL_MAX_CHARS || !EMAIL.matches(it.value)) throw UsageException("--$option needs an email address, got '${it.value}'")
            }
        }

        private fun list(args: Args, option: String, parse: (String) -> ContactEntry): List<ContactEntry> {
            val texts = args.all(option)
            if (texts.size > MAX_ENTRIES) throw UsageException("--$option can be given at most $MAX_ENTRIES times")
            val entries = texts.map(parse)
            if (entries.distinctBy { it.value }.size != entries.size) throw UsageException("--$option names the same value twice")
            return entries
        }

        private fun parse(text: String, option: String, labels: List<ContactLabel>): ContactEntry {
            val line = ItemText.parseRequiredLine(text, option)
            if (':' !in line) return ContactEntry(ContactLabel.OTHER, line)
            val word = line.substringBefore(':').trim().lowercase()
            val label = labels.firstOrNull { it.key == word }
                ?: throw UsageException("--$option takes a label from ${labels.joinToString { it.key }}, got '$word'")
            return ContactEntry(label, line.substringAfter(':').trim())
        }
    }
}
