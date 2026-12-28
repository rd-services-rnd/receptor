package receptor.core.modules

internal fun String.hasAtMostCodePoints(limit: Int): Boolean =
    length <= limit * 2 && codePointCount(0, length) <= limit && Charsets.UTF_8.newEncoder().canEncode(this)
