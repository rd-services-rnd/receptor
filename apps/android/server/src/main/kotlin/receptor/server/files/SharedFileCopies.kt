package receptor.server.files

import receptor.core.shared.AgentPath
import java.io.File

interface SharedFileCopies {
    suspend fun <T> withCopy(path: AgentPath.Shared, connectionId: String, use: (copy: File, shownPath: String) -> T): T
}
