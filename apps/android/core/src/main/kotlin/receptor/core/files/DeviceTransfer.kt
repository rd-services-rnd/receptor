package receptor.core.files

import receptor.core.gateway.DeviceSet
import java.net.URLDecoder

object DeviceTransfer {
    const val PATH = "/f/device."
    const val PROOF = "x-receptor-transfer"
    const val SOURCE = "x-receptor-source"
    const val FILENAME = "x-receptor-filename"
    private val opaque = Regex("[a-zA-Z0-9_-]{32,4096}")

    class Proof private constructor(val value: String) {
        companion object {
            fun find(value: String): Proof? = if (opaque.matches(value)) Proof(value) else null
        }
    }

    class Link private constructor(val url: String) {
        companion object {
            fun find(origin: String, url: String): Link? {
                val prefix = origin + PATH
                return if (origin.startsWith("https://") && url.startsWith(prefix) && opaque.matches(url.removePrefix(prefix))) Link(url) else null
            }
        }
    }

    class FileInfo private constructor(val source: DeviceSet.Handle, val name: String) {
        companion object {
            fun find(source: String, encoded: String): FileInfo? {
                val device = DeviceSet.Handle.find(source) ?: return null
                if (!Regex("(?:[a-zA-Z0-9._~-]|%[a-fA-F0-9]{2})+").matches(encoded)) return null
                val name = URLDecoder.decode(encoded, Charsets.UTF_8).trimStart('.')
                if (name.isBlank() || name.any { it.isISOControl() || it == '/' || it == '\\' }) return null
                return FileInfo(device, name)
            }
        }
    }
}
