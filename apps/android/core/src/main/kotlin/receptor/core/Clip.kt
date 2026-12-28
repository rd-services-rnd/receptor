package receptor.core

object Clip {
    const val DEFAULT_LIMIT = 16 * 1024

    fun headSize(limit: Int) = limit * 3 / 8
    fun tailSize(limit: Int) = limit - headSize(limit)

    fun join(head: ByteArray, tail: ByteArray, omittedBytes: Long): String {
        var end = head.size
        var i = end - 1
        var back = 0
        while (i >= 0 && isContinuation(head[i]) && back < 3) { i--; back++ }
        if (i >= 0) {
            val lead = head[i].toInt() and 0xff
            val need = when {
                lead >= 0xf0 -> 4
                lead >= 0xe0 -> 3
                lead >= 0xc0 -> 2
                else -> 1
            }
            if (need > back + 1) end = i
        }
        var start = 0
        while (start < tail.size && isContinuation(tail[start])) start++
        return String(head, 0, end, Charsets.UTF_8) +
            "\n…[$omittedBytes bytes cut; full output in output_path]…\n" +
            String(tail, start, tail.size - start, Charsets.UTF_8)
    }

    private fun isContinuation(b: Byte) = (b.toInt() and 0xc0) == 0x80
}
