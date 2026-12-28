package receptor.core.modules

object ModuleDeclarationLimits {
    const val VERSION = 1
    const val MAX_BYTES = 16_384
    const val MAX_DEPTH = 16
    const val MAX_ID_CHARS = 128
    const val MAX_ABILITY_ID_CHARS = 48
    const val MAX_TITLE_CODE_POINTS = 80
    const val MAX_DESCRIPTION_CODE_POINTS = 240
    const val MAX_INTERFACES = 16
    const val MAX_REQUIRES = 8
    const val MAX_INTERFACE_KEY_CHARS = 64
    const val MAX_INTERFACE_MAJOR = Int.MAX_VALUE
    const val MAX_ABILITIES = 32

    private const val END_OF_STRING = """(?![\s\S])"""

    val moduleIdPattern = Regex("^[a-z][a-z0-9]*(\\.[a-z][a-z0-9]*)+$END_OF_STRING")
    val abilityIdPattern = Regex("^[a-z][a-z0-9]*(-[a-z0-9]+)*$END_OF_STRING")
    val interfacePattern = Regex("^[a-z][a-z0-9]*(\\.[a-z][a-z0-9]*)*/[1-9][0-9]*$END_OF_STRING")
    val displayTextPattern = Regex("^[^\\u0000-\\u001f\\u007f-\\u009f\\u2028\\u2029]+$END_OF_STRING")
}
