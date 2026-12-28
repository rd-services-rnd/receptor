package app.receptor.broker.ui.screens.abilities

import androidx.compose.runtime.saveable.Saver
import receptor.core.abilities.GrantFlow

internal val GrantFlowSaver = Saver<GrantFlow, List<Int>>(
    save = { flow ->
        when (flow) {
            GrantFlow.Idle -> emptyList()
            is GrantFlow.Started -> listOf(flow.grantedAtStart, flow.resumesAtStart, if (flow.waitsForShellReport) 1 else 0)
        }
    },
    restore = { saved ->
        if (saved.size == 3) GrantFlow.Started(grantedAtStart = saved[0], resumesAtStart = saved[1], waitsForShellReport = saved[2] == 1) else GrantFlow.Idle
    },
)
