package receptor.core.update

import receptor.core.wire.Wire

private const val PLAY_DETAILS_PAGE = "https://play.google.com/store/apps/details?id="
private const val PLAY_STORE_PACKAGE = "com.android.vending"

enum class InstallSource(val receptorPage: String, val connectionServicePage: String?, val hint: String, val checkLine: String) {
    RECEPTOR_SH(
        "https://receptor.sh/install",
        "https://receptor.sh/install#connection-service",
        "The owner installs new versions from receptor.sh/install.",
        "Receptor doesn't update itself. The owner installs new versions from receptor.sh/install.",
    ),
    GOOGLE_PLAY(
        PLAY_DETAILS_PAGE + Wire.BROKER_PACKAGE,
        null,
        "Google Play updates Receptor.",
        "Google Play keeps Receptor up to date.",
    ),
    ;

    companion object {
        fun of(installingPackage: String?): InstallSource = if (installingPackage == PLAY_STORE_PACKAGE) GOOGLE_PLAY else RECEPTOR_SH
    }
}
