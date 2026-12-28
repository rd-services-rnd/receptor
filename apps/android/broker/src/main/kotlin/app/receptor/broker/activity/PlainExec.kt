package app.receptor.broker.activity

import app.receptor.broker.R
import androidx.annotation.StringRes
import app.receptor.broker.activity.ActivityFeed.Kind
import receptor.core.mcp.ReceptorCommandLine

enum class PlainExec(val kind: Kind, @StringRes val ranOnce: Int, @StringRes val ranMany: Int) {
    OWN_PROGRAM(Kind.SHELL, R.string.feed_ran_shell_command, R.string.activity_ran_shell_commands),
    RECEPTOR_COMMAND(Kind.COMMAND, R.string.feed_ran, R.string.activity_ran_commands);

    companion object {
        fun toPlainExec(command: String): PlainExec =
            if (ReceptorCommandLine.isOneReceptorCommand(command)) RECEPTOR_COMMAND else OWN_PROGRAM

        fun getByKind(kind: Kind): PlainExec = entries.first { it.kind == kind }
    }
}
