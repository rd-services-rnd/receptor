package receptor.server.http

import receptor.core.Clock
import receptor.core.auth.PairingWindow

fun heldPairingWindow() = PairingWindow(Clock { 0 }).apply { hold() }
