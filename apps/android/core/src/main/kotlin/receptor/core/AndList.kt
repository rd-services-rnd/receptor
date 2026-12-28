package receptor.core

fun List<String>.toAndList(): String =
    if (size <= 1) joinToString() else dropLast(1).joinToString(", ") + " and " + last()
