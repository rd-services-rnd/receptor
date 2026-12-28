package receptor.core.doctor

enum class StandbyBucket(val label: String) {
    ACTIVE("active"),
    WORKING_SET("working set"),
    FREQUENT("frequent"),
    RARE("rare"),
    RESTRICTED("restricted"),
    EXEMPT("exempt"),
    UNKNOWN("unknown"),
}
