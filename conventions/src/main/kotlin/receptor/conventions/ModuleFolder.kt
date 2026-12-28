package receptor.conventions

private const val ANDROID_ROOT = "apps/android"

enum class ModuleFolder(val moduleName: String, val path: String, private val kind: Kind = Kind.ANDROID_PROJECT) {
    CORE("core", "$ANDROID_ROOT/core"),
    SHELL("shell", "$ANDROID_ROOT/shell"),
    SERVER("server", "$ANDROID_ROOT/server"),
    BROKER("broker", "$ANDROID_ROOT/broker"),
    RUNTIME("runtime", "$ANDROID_ROOT/runtime"),
    ANDROIDKIT("androidkit", "$ANDROID_ROOT/androidkit"),
    UIKIT("uikit", "$ANDROID_ROOT/uikit"),
    SHELLKIT("shellkit", "$ANDROID_ROOT/shellkit"),
    SANDBOX("sandbox", "$ANDROID_ROOT/sandbox"),
    SCREEN("modules:screen", "$ANDROID_ROOT/modules/screen"),
    PIN("modules:pin", "$ANDROID_ROOT/modules/pin"),
    SMS("modules:sms", "$ANDROID_ROOT/modules/sms"),
    PLACES("modules:places", "$ANDROID_ROOT/modules/places"),
    MODULE_SHARED("modules:shared", "$ANDROID_ROOT/modules/shared", Kind.KOTLIN_SOURCE),
    CONVENTIONS("conventions", "conventions", Kind.KOTLIN_SOURCE),
    CLI("cli", "$ANDROID_ROOT/cli", Kind.OTHER),
    RELAY("relay", "services/relay", Kind.OTHER),
    NATIVE("native", "$ANDROID_ROOT/native", Kind.OTHER),
    IOS("ios", "apps/ios", Kind.OTHER),
    ;

    private enum class Kind { ANDROID_PROJECT, KOTLIN_SOURCE, OTHER }

    val isKotlin: Boolean get() = kind != Kind.OTHER
    val androidProjectPath: String? get() = if (kind == Kind.ANDROID_PROJECT) ":$moduleName" else null

    companion object {
        const val GRADLE_ROOT = ANDROID_ROOT
        val NATIVE_BUILD_OUTPUT = setOf("work", "out").map { "${NATIVE.path}/$it" }.toSet()
        val DEFAULT_PATHS: Map<String, String> = entries.associate { it.moduleName to it.path }
    }
}
