package app.receptor.broker.sandbox

import receptor.core.policy.AgentRecord
import receptor.core.features.Features
import receptor.core.sandbox.SandboxAssignment
import receptor.core.sandbox.SandboxSlot

internal fun buildSandboxAssignments(
    listConnectionIds: () -> List<String>,
    findStoredAgent: (String) -> AgentRecord?,
    getFeatures: () -> Features,
    store: SandboxAssignments.Store,
    listInstalled: () -> Map<SandboxSlot, Int>,
    isInstalledPeer: (SandboxSlot, Int) -> Boolean,
    newId: () -> String,
    requestStop: (SandboxAssignment, (Boolean) -> Unit) -> Unit,
    recordEvent: (String) -> Unit,
    onChanged: () -> Unit,
): SandboxAssignments = SandboxAssignments(
    listCodeByConnection = {
        listConnectionIds().mapNotNull { id ->
            findStoredAgent(id)?.let { id to it.settings.code }
        }.toMap()
    },
    store = store,
    listInstalled = listInstalled,
    newId = newId,
    requestStop = requestStop,
    recordEvent = recordEvent,
    onChanged = onChanged,
    getCodeCeiling = { getFeatures().widestSettings.code },
    listConnectionIds = listConnectionIds,
    isInstalledPeer = isInstalledPeer,
)
