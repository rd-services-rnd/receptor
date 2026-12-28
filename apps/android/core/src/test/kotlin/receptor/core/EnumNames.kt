package receptor.core

fun <E : Enum<E>> constantNamesFollowingKeys(entries: List<E>, key: (E) -> String): List<String> =
    entries.map { key(it).uppercase().replace('.', '_').replace('-', '_') }
