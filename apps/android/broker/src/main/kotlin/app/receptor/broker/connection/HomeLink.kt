package app.receptor.broker.connection

import app.receptor.broker.BrokerApp
import receptor.core.connection.HomeLinkStatus

internal fun BrokerApp.getHomeLinkStatus(status: ShellControl.Status): HomeLinkStatus = HomeLinkStatus.evaluate(
    isPaused = access.isPaused(),
    isSetupDone = prefs.setupDone,
    hostedKind = prefs.parseHostedKind(),
    hostedState = status.hostedState,
    hasAddress = status.hostedUrl != null,
    hostedError = status.hostedError,
    connectingSinceMs = status.hostedConnectingSinceMs,
    lastFailure = status.hostedLastFailure,
    nowMs = clock.now(),
)
