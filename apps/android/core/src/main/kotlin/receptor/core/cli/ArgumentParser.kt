package receptor.core.cli

class ArgumentParser<T>(val parse: (Args, ArgumentContext, (String) -> Unit) -> T) {
    constructor(parse: (Args, (String) -> Unit) -> T) : this({ args, _, record -> parse(args, record) })
}

class ArgumentContext(val cwd: String?, val home: String?)

fun <T> parseArgument(recordInputFailure: (String) -> Unit, parse: () -> T): Result<T> =
    runCatching(parse).onFailure { recordInputFailure("Invalid command arguments") }
