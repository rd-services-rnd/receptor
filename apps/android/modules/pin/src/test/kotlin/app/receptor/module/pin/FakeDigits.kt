package app.receptor.module.pin

internal class FakeDigits(override var text: String = "") : TypedDigits {
    override fun clear() {
        text = ""
    }
}
