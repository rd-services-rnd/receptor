package receptor.core.policy

import receptor.core.cli.Description

data class RequestStep(val number: Int, val description: Description?, val command: String)
