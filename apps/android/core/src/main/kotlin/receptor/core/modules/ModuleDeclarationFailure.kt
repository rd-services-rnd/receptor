package receptor.core.modules

class ModuleDeclarationFailure internal constructor(val field: Field, val reason: Reason) :
    IllegalArgumentException("Module declaration ${field.key}: ${reason.key}") {

    enum class Field(val key: String) {
        DOCUMENT("declaration"),
        VERSION("version"),
        ID("id"),
        INTERFACES("interfaces"),
        REQUIRES("requires"),
        ABILITIES("abilities"),
        SWITCHES("switches"),
        GRANTS("grants"),
        GUIDES("guides"),
        TOPIC("topic"),
        DIGEST("digest"),
        SIZE("size"),
        CHOICES("choices"),
        LEVEL("level"),
        SETTINGS_ACTIVITY("settingsActivity"),
        SLOT("slot"),
        TITLE("title"),
        DESCRIPTION("description"),
        INTERFACE("interface"),
        TIER("tier"),
        PERMISSIONS("permissions"),
    }

    enum class Reason(val key: String) {
        INVALID("invalid"),
        MISSING("missing"),
        LIMIT("limit"),
        DUPLICATE("duplicate"),
        UNSUPPORTED("unsupported"),
    }
}
