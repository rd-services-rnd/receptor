package app.receptor.broker.modules

internal interface ModulePackages {
    fun listModuleServices(): List<DiscoveredService>?
    fun readDeclarationBytes(service: DiscoveredService, resourceId: Int): ByteArray?
    fun findPackage(packageName: String): DiscoveredPackage?
    fun hasSigningCertificate(packageName: String, sha256Digest: ByteArray): Boolean?
}
