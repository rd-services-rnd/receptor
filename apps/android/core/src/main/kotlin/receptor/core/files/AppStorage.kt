package receptor.core.files

import receptor.core.sandbox.SandboxSlot
import receptor.core.wire.Wire

sealed interface AppStorage {
    data object Front : AppStorage

    data class Sandbox(val slot: SandboxSlot) : AppStorage

    data object Elsewhere : AppStorage

    companion object {
        fun isInsideSharedStorage(path: String): Boolean =
            isAtOrBelow(path, Wire.SHARED_STORAGE) || isAtOrBelow(path, Wire.SHARED_STORAGE_LINK)

        internal fun isAtOrBelow(path: String, directory: String): Boolean =
            path == directory || path.startsWith("$directory/")
    }
}
