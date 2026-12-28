package receptor.core.cli

object BatchWords {
    fun parse(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var i = 0
        var inWord = false
        while (i < line.length) {
            val c = line[i]
            when {
                c == '\'' -> {
                    val end = line.indexOf('\'', i + 1)
                    require(end >= 0) { "a ' quote isn't closed" }
                    cur.append(line, i + 1, end); i = end; inWord = true
                }
                c == '"' -> {
                    i++
                    while (i < line.length && line[i] != '"') {
                        if (line[i] == '\\' && i + 1 < line.length) { i++ }
                        cur.append(line[i]); i++
                    }
                    require(i < line.length) { "a \" quote isn't closed" }
                    inWord = true
                }
                c == '\\' && i + 1 < line.length -> { cur.append(line[i + 1]); i++; inWord = true }
                c.isWhitespace() -> { if (inWord) { out += cur.toString(); cur.clear(); inWord = false } }
                c in "$`;|&<>" && !inWord && cur.isEmpty() && c != '$' -> throw IllegalArgumentException("'$c' isn't allowed: steps are receptor arguments, not shell")
                else -> { cur.append(c); inWord = true }
            }
            i++
        }
        if (inWord) out += cur.toString()
        return out
    }
}
