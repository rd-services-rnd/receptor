package receptor.core.abilities

data class GrantPart(val kind: PartKind, val grant: PartGrant, val isOptional: Boolean = false, val isForChanges: Boolean = false) {
    companion object {
        fun listRequired(parts: List<GrantPart>): List<GrantPart> = parts.filterNot { it.isOptional }

        fun listForReading(parts: List<GrantPart>): List<GrantPart> = parts.filterNot { it.isForChanges }

        fun listAskedTogether(parts: List<GrantPart>): List<GrantPart> {
            val missingKinds = listRequired(parts).filter { it.grant == PartGrant.MISSING }.map { it.kind.grantKind }.toSet()
            return parts.filter { !it.isOptional || it.kind.grantKind in missingKinds }
        }
    }
}
