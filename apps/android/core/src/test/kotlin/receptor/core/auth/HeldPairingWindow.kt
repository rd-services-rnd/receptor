package receptor.core.auth

import receptor.core.Clock

fun heldPairingWindow() = PairingWindow(Clock { 0 }).apply { hold() }
