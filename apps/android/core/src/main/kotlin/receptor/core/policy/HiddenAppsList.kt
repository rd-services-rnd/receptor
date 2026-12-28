package receptor.core.policy

data class HiddenAppsList(val allowed: List<String>, val notAllowed: List<String>, val handHidden: List<String>) {
    companion object {
        fun build(
            allowed: Set<String>,
            declined: Set<String>,
            handHidden: Set<String>,
            pinned: Set<String>,
            isInstalled: (String) -> Boolean,
        ): HiddenAppsList {
            fun isListed(pkg: String) = pkg in pinned || isInstalled(pkg)
            val hand = handHidden.filter(::isListed)
            val pinnedWithoutRule = pinned.filter { it !in hand && it !in allowed && it !in declined }
            return HiddenAppsList((allowed - handHidden).filter(::isListed), (declined - handHidden).filter(::isListed) + pinnedWithoutRule, hand)
        }
    }
}
