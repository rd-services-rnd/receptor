package receptor.core.policy

import receptor.core.apps.SystemPackages

object AppAllowance {
    fun buildAllowPickerExclusions(hidden: Set<String>, allowed: Iterable<String>): Set<String> =
        hidden + allowed + SystemPackages.NEVER_TOUCH
}
