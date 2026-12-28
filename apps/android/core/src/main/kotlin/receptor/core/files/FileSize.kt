package receptor.core.files

object FileSize {
    const val BYTES_PER_MB = 1_000_000L
    const val UPLOAD_LIMIT_TEMPLATE = "Uploads through the Receptor address can be up to {mb} MB."
    private const val MEGABYTES_PLACEHOLDER = "{mb}"

    fun toMegabytesText(bytes: Long): String = "${bytes / BYTES_PER_MB} MB"

    fun toUploadLimitText(bytes: Long): String = UPLOAD_LIMIT_TEMPLATE.replace(MEGABYTES_PLACEHOLDER, (bytes / BYTES_PER_MB).toString())
}
