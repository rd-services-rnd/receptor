package receptor.core.abilities

data class GrantStep(val kind: GrantKind, val permissions: List<String> = emptyList()) {
    companion object {
        val INSTALL_SHELL = GrantStep(GrantKind.INSTALL_SHELL)

        fun buildFor(part: PartKind, isShellInstalled: Boolean, sdkLevel: Int): GrantStep =
            build(part.toGrantKind(isShellInstalled), listOf(part), sdkLevel)

        fun build(kind: GrantKind, parts: List<PartKind>, sdkLevel: Int): GrantStep =
            if (kind == GrantKind.INSTALL_SHELL) INSTALL_SHELL else GrantStep(kind, parts.flatMap { it.listAskablePermissions(sdkLevel) }.distinct())
    }
}
