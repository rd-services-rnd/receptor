package receptor.core.android

object DefaultBrowser {
    const val ANY_PAGE_SCHEME = "http"
    private const val APP_CHOOSER = "android"

    fun find(resolvedPackage: String?): String? = resolvedPackage?.takeIf { it != APP_CHOOSER }
}
