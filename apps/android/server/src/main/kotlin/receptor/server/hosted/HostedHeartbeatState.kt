package receptor.server.hosted

import receptor.core.wire.RuntimeHeartbeat

fun HostedLink.State.toHeartbeatState(): String = when (this) {
    HostedLink.State.Off -> RuntimeHeartbeat.HOSTED_OFF
    HostedLink.State.Connecting -> RuntimeHeartbeat.HOSTED_CONNECTING
    is HostedLink.State.Asleep -> if (isLinked) RuntimeHeartbeat.HOSTED_ASLEEP else RuntimeHeartbeat.HOSTED_NOT_LINKED
    is HostedLink.State.Failed -> RuntimeHeartbeat.HOSTED_FAILED
    HostedLink.State.GivenUp -> RuntimeHeartbeat.HOSTED_GIVEN_UP
}
