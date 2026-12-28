package receptor.core.features

enum class Feature(val what: String) {
    CODE("running code"),
    TEXT_MESSAGES("text messages"),
    PLACES("background location"),
    SCREEN_CONTROL("the screen"),
    PIN_UNLOCK("saved PINs"),
}
