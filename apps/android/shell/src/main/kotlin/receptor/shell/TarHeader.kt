package receptor.shell

import java.io.IOException
import java.nio.charset.StandardCharsets.UTF_8

data class TarHeader(val name: String, val type: Type, val size: Long, val mode: Int, val linkName: String) {
    enum class Type(val flag: Char) {
        FILE('0'), LINK('2'), FOLDER('5'), EXTENDED('x'), OTHER('?');

        companion object {
            fun find(flag: Char): Type = when (flag) {
                '0', NUL -> FILE
                else -> entries.firstOrNull { it.flag == flag && it != OTHER } ?: OTHER
            }
        }
    }

    fun toBlock(): ByteArray {
        val block = ByteArray(BLOCK_BYTES)
        writeText(block, NAME_AT, NAME_BYTES, name)
        writeOctal(block, MODE_AT, NUMBER_BYTES, mode.toLong())
        writeOctal(block, OWNER_AT, NUMBER_BYTES, 0)
        writeOctal(block, GROUP_AT, NUMBER_BYTES, 0)
        writeOctal(block, SIZE_AT, SIZE_BYTES, size)
        writeOctal(block, TIME_AT, SIZE_BYTES, 0)
        block[TYPE_AT] = type.flag.code.toByte()
        writeText(block, LINK_AT, NAME_BYTES, linkName)
        writeText(block, MAGIC_AT, MAGIC.length, MAGIC)
        writeText(block, VERSION_AT, VERSION.length, VERSION)
        CHECKSUM_RANGE.forEach { block[it] = SPACE }
        val sum = block.sumOf { it.toInt() and 0xff }
        writeText(block, CHECKSUM_AT, CHECKSUM_DIGITS, sum.toString(8).padStart(CHECKSUM_DIGITS, '0'))
        block[CHECKSUM_AT + CHECKSUM_DIGITS] = 0
        return block
    }

    companion object {
        const val BLOCK_BYTES = 512
        const val NAME_BYTES = 100
        const val MAX_SIZE = 0x1FFFFFFFFL
        private const val NUL = '\u0000'
        private const val SPACE = ' '.code.toByte()
        private const val MAGIC = "ustar\u0000"
        private const val VERSION = "00"
        private const val NAME_AT = 0
        private const val MODE_AT = 100
        private const val OWNER_AT = 108
        private const val GROUP_AT = 116
        private const val SIZE_AT = 124
        private const val TIME_AT = 136
        private const val CHECKSUM_AT = 148
        private const val CHECKSUM_DIGITS = 6
        private const val TYPE_AT = 156
        private const val LINK_AT = 157
        private const val MAGIC_AT = 257
        private const val VERSION_AT = 263
        private const val PREFIX_AT = 345
        private const val PREFIX_BYTES = 155
        private const val NUMBER_BYTES = 8
        private const val SIZE_BYTES = 12
        private val CHECKSUM_RANGE = CHECKSUM_AT until CHECKSUM_AT + NUMBER_BYTES

        fun fits(text: String): Boolean = text.toByteArray(UTF_8).size <= NAME_BYTES

        fun isEnd(block: ByteArray): Boolean = block.all { it.toInt() == 0 }

        fun parse(block: ByteArray): TarHeader {
            val stored = readOctal(block, CHECKSUM_AT, NUMBER_BYTES)
            val copy = block.copyOf().also { b -> CHECKSUM_RANGE.forEach { b[it] = SPACE } }
            if (stored != copy.sumOf { it.toLong() and 0xff }) throw IOException("tar header checksum mismatch")
            val prefix = readText(block, PREFIX_AT, PREFIX_BYTES)
            val name = readText(block, NAME_AT, NAME_BYTES).let { if (prefix.isEmpty()) it else "$prefix/$it" }
            val size = readOctal(block, SIZE_AT, SIZE_BYTES)
            if (size !in 0..MAX_SIZE) throw IOException("tar entry size out of range")
            return TarHeader(name, Type.find(block[TYPE_AT].toInt().toChar()), size, readOctal(block, MODE_AT, NUMBER_BYTES).toInt(), readText(block, LINK_AT, NAME_BYTES))
        }

        fun countPadding(size: Long): Int = ((BLOCK_BYTES - size % BLOCK_BYTES) % BLOCK_BYTES).toInt()

        private fun writeText(block: ByteArray, at: Int, length: Int, text: String) {
            val bytes = text.toByteArray(UTF_8)
            if (bytes.size > length) throw IOException("tar field too long")
            bytes.copyInto(block, at)
        }

        private fun writeOctal(block: ByteArray, at: Int, length: Int, value: Long) {
            if (value < 0 || value.toString(8).length > length - 1) throw IOException("tar number out of range")
            writeText(block, at, length - 1, value.toString(8).padStart(length - 1, '0'))
        }

        private fun readText(block: ByteArray, at: Int, length: Int): String {
            val end = (at until at + length).firstOrNull { block[it].toInt() == 0 } ?: (at + length)
            return String(block, at, end - at, UTF_8)
        }

        private fun readOctal(block: ByteArray, at: Int, length: Int): Long {
            val text = readText(block, at, length).trim { it == ' ' || it == NUL }
            if (text.isEmpty()) return 0
            return text.toLongOrNull(8) ?: throw IOException("tar number unreadable")
        }
    }
}
