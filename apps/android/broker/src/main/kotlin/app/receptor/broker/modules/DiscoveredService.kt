package app.receptor.broker.modules

internal data class DiscoveredService(
    val packageName: String,
    val isExported: Boolean,
    val requiredPermission: String?,
    val declarationResourceId: Int?,
    val className: String = "",
)
