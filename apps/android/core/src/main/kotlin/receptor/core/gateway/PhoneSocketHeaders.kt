package receptor.core.gateway

data class PhoneSocketHeaders(val appVersion: String?, val deviceName: String?) {
    fun toPairs(): List<Pair<String, String>> =
        listOfNotNull(PLATFORM to ANDROID, appVersion?.let { APP_VERSION to it }, deviceName?.let { DEVICE_NAME to it })

    companion object {
        const val PLATFORM = "receptor-platform"
        const val ANDROID = "android"
        const val APP_VERSION = "receptor-app-version"
        const val DEVICE_NAME = "receptor-device-name"
        const val DEVICE_NAME_MAX_CHARS = 64
        private val VERSION = Regex("^[0-9A-Za-z][0-9A-Za-z.+-]{0,31}$")
        private val SPACES = Regex(" +")

        fun of(appVersion: String?, deviceName: String?): PhoneSocketHeaders =
            PhoneSocketHeaders(appVersion?.takeIf { VERSION.matches(it) }, deviceName?.let(::toHeaderName))

        private fun toHeaderName(name: String): String? =
            name.map { if (it.isWhitespace()) ' ' else it }.filter { it in ' '..'~' }.joinToString("").replace(SPACES, " ").trim().take(DEVICE_NAME_MAX_CHARS).trim().ifEmpty { null }
    }
}
