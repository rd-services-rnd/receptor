package app.receptor.broker.modules

internal data class DiscoveredPackage(
    val packageName: String,
    val label: String,
    val signerDigests: Set<String>,
    val requestedPermissions: List<String>,
    val hasInternet: Boolean,
    val installedAtMs: Long,
    val updatedAtMs: Long,
    val usesAccessibility: Boolean = false,
    val hasTooManyPermissions: Boolean = false,
)
