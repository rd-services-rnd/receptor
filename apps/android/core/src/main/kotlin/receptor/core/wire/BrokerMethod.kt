package receptor.core.wire

enum class BrokerMethod(val key: String) {
    AUTH_REGISTER("auth.register"),
    AUTH_AUTHORIZE("auth.authorize"),
    AUTH_POLL("auth.poll"),
    AUTH_TOKEN("auth.token"),
    AUTH_AVAILABLE("auth.available"),
    REQUESTS_WAITING("requests.waiting"),
    CALL_SUMMARY("call.summary"),
    AUTH_CHECK("auth.check"),
    GATEWAY_READS("gateway.reads"),
    GATEWAY_SUPPORT("gateway.support"),
    AUDIT_RECORD("audit.record"),
    FILES_SHARE("files.share"),
    FILES_UPLOAD("files.upload"),
    FILES_UPLOADED("files.uploaded"),
    TRIGGER_NEXT("trigger.next"),
    TRIGGER_RESULT("trigger.result"),
    RUNTIME_HEARTBEAT("runtime.heartbeat"),
    GRANT_END("grant.end"),
    GRANT_CREATE("grant.create"),
    GRANT_EXTEND("grant.extend"),
    GATEWAY_USAGE_LIMIT("gateway.usage_limit"),
    GATEWAY_LINK_CODE("gateway.link_code"),
    ACTIVITY_PAGE("activity.page"),
    CONNECTION_HEALTH("connection.health"),
    REMOTE_NARROW("remote.narrow"),
    UPDATE_FEED("update.feed"),
    EGRESS_POLICY("egress.policy"),
    EGRESS_ASK("egress.ask"),
    EGRESS_REPORT("egress.report"),
    ;

    companion object {
        fun find(key: String): BrokerMethod? = entries.firstOrNull { it.key == key }
    }
}
