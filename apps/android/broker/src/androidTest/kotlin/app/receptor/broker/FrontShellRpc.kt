package app.receptor.broker

import android.os.Process
import app.receptor.broker.connection.BrokerRpc
import receptor.core.wire.Peer
import receptor.core.wire.PeerApp
import receptor.core.wire.PeerInstance
import receptor.core.wire.RuntimeInstance

fun buildFrontShellRpc(app: BrokerApp, instanceId: String): BrokerRpc =
    BrokerRpc(app, PeerInstance(Peer(PeerApp.Front, Process.myUid()), RuntimeInstance.parse(instanceId)))
