package receptor.core.policy

import receptor.core.wire.ExecMode

enum class CodeAccess(val key: String) {
    NONE("none"),
    OFFLINE("offline"),
    ONLINE("online"),
    ;

    val runsCode: Boolean get() = this != NONE

    val execMode: ExecMode get() = if (runsCode) ExecMode.SHELL else ExecMode.RECEPTOR

    fun isNarrowerOrEqual(other: CodeAccess): Boolean = ordinal <= other.ordinal

    companion object {
        const val STATUS_KEY = "code"

        fun find(key: String?): CodeAccess? = entries.firstOrNull { it.key == key }

        fun toNarrower(a: CodeAccess, b: CodeAccess): CodeAccess = if (a.isNarrowerOrEqual(b)) a else b
    }
}
