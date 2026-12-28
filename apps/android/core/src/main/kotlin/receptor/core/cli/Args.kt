package receptor.core.cli

class Args private constructor(
    val positionals: List<String>,
    private val values: Map<String, List<String>>,
    private val flags: Set<String>,
) {
    fun flag(name: String) = name in flags
    fun opt(name: String): String? = values[name]?.lastOrNull()
    fun all(name: String): List<String> = values[name].orEmpty()

    fun int(name: String): Int? = opt(name)?.let {
        it.toIntOrNull() ?: throw UsageException("--$name needs a whole number, got '$it'")
    }

    fun positional(index: Int, label: String): String =
        positionals.getOrNull(index) ?: throw UsageException("missing $label")

    private sealed interface Token {
        val words: List<String>

        class Positional(val text: String) : Token {
            override val words = listOf(text)
        }

        data object Separator : Token {
            override val words = listOf(SEPARATOR)
        }

        class Named(val key: String, val option: Opt?, val inlineValue: String?, val nextWord: String?, first: String) : Token {
            override val words = listOfNotNull(first, nextWord)
        }

        class Short(val word: String) : Token {
            override val words = listOf(word)
        }
    }

    companion object {
        private const val SEPARATOR = "--"

        fun parse(argv: List<String>, options: List<Opt>): Args {
            val positionals = mutableListOf<String>()
            val values = mutableMapOf<String, MutableList<String>>()
            val flags = mutableSetOf<String>()
            for (token in readTokens(argv, options)) {
                when (token) {
                    is Token.Positional -> positionals += token.text
                    Token.Separator -> Unit
                    is Token.Short -> if (token.word == "-h") flags += "help" else throw UsageException("unknown option ${token.word} (use --long-form options)")
                    is Token.Named -> {
                        val key = token.key
                        val option = token.option ?: throw UsageException("unknown option --$key")
                        if (option.value == null) {
                            if (token.inlineValue != null) throw UsageException("--$key takes no value")
                            flags += key
                        } else {
                            val value = token.inlineValue ?: token.nextWord ?: throw UsageException("--$key needs a value (${option.value})")
                            values.getOrPut(key) { mutableListOf() } += value
                        }
                    }
                }
            }
            return Args(positionals, values, flags)
        }

        fun listWordsWithout(argv: List<String>, options: List<Opt>, omitted: Set<String>): List<String> =
            readTokens(argv, options).filterNot { it is Token.Named && it.option != null && it.key in omitted }.flatMap { it.words }.toList()

        private fun readTokens(argv: List<String>, options: List<Opt>): Sequence<Token> = sequence {
            val byName = options.associateBy { it.name }
            var i = 0
            var onlyPositionals = false
            while (i < argv.size) {
                val word = argv[i++]
                when {
                    onlyPositionals || !word.startsWith("-") || word == "-" -> yield(Token.Positional(word))
                    word == SEPARATOR -> {
                        onlyPositionals = true
                        yield(Token.Separator)
                    }
                    !word.startsWith("--") -> yield(Token.Short(word))
                    else -> {
                        val body = word.substring(2)
                        val key = body.substringBefore('=')
                        val inlineValue = if ('=' in body) body.substringAfter('=') else null
                        val option = byName[key]
                        val nextWord = if (option?.value != null && inlineValue == null) argv.getOrNull(i++) else null
                        yield(Token.Named(key, option, inlineValue, nextWord, word))
                    }
                }
            }
        }
    }
}
