package receptor.server.http

enum class ReferrerPolicy(val header: String) {
    NO_REFERRER("no-referrer"),
    SAME_ORIGIN("same-origin"),
}
