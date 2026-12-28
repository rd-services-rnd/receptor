package receptor.core.doctor

import receptor.core.cli.Times

object DoctorRules {
    fun listFindings(facts: DoctorFacts): List<Finding> = listEveryFinding(facts).filter { facts.features.has(it.check.feature) }

    private fun listEveryFinding(facts: DoctorFacts): List<Finding> = buildList {
        val vendor = facts.device.vendor
        add(androidFinding(facts.device))
        addAll(listOfNotNull(batteryFinding(facts.receptor, vendor), backgroundFinding(facts.receptor), standbyFinding(facts.receptor)))
        add(shellConditionFinding(facts.shell))
        add(serviceFinding(Check.ACCESSIBILITY, "Accessibility service", "receptor screen", facts.accessibility, SettingsScreen.ACCESSIBILITY))
        add(serviceFinding(Check.NOTIFICATION_LISTENER, "Notification access", "receptor notif", facts.notificationListener, SettingsScreen.NOTIFICATION_LISTENER))
        add(autostartFinding(vendor))
        add(childProcessFinding(facts.childProcesses))
    }

    private fun androidFinding(device: DeviceFacts) = Finding(
        Check.ANDROID, FindingStatus.OK,
        "Android ${device.androidRelease} (API ${device.sdkInt}), security patch ${device.securityPatch}",
    )

    private fun batteryFinding(facts: AppFacts, vendor: Vendor): Finding {
        if (facts.isBatteryUnrestricted) return Finding(Check.RECEPTOR_BATTERY, FindingStatus.OK, "Receptor: battery optimisation is off")
        return Finding(Check.RECEPTOR_BATTERY, FindingStatus.PROBLEM, "Receptor: battery optimisation is on, so Android may stop it in the background",
            "${vendor.batteryPath}.", SettingsScreen.BATTERY_OPTIMISATION)
    }

    private fun backgroundFinding(facts: AppFacts): Finding = when (facts.background) {
        BackgroundRestriction.RESTRICTED -> Finding(Check.RECEPTOR_BACKGROUND, FindingStatus.PROBLEM, "Receptor: background activity is restricted",
            "App info > Receptor > Battery: choose Unrestricted.", SettingsScreen.APP_DETAILS)
        BackgroundRestriction.NOT_RESTRICTED -> Finding(Check.RECEPTOR_BACKGROUND, FindingStatus.OK, "Receptor: background activity is allowed")
        BackgroundRestriction.UNKNOWN ->
            if (facts.isBatteryUnrestricted) Finding(Check.RECEPTOR_BACKGROUND, FindingStatus.OK, "Receptor: background activity is allowed, because battery use is unrestricted")
            else Finding(Check.RECEPTOR_BACKGROUND, FindingStatus.UNKNOWN, "Receptor: Receptor can't read whether background activity is restricted",
                "App info > Receptor > Battery: check it isn't set to Restricted.", SettingsScreen.APP_DETAILS)
    }

    private fun standbyFinding(facts: AppFacts): Finding? {
        val detail = "Receptor: standby bucket is ${facts.standbyBucket.label}"
        return when (facts.standbyBucket) {
            StandbyBucket.UNKNOWN -> null
            StandbyBucket.RARE -> Finding(Check.RECEPTOR_STANDBY_BUCKET, FindingStatus.ATTENTION, detail,
                "Open Receptor now and then, or set its battery use to Unrestricted, so Android keeps it ready.", SettingsScreen.BATTERY_OPTIMISATION)
            StandbyBucket.RESTRICTED -> Finding(Check.RECEPTOR_STANDBY_BUCKET, FindingStatus.PROBLEM, detail,
                "Set Receptor's battery use to Unrestricted, then open it once.", SettingsScreen.BATTERY_OPTIMISATION)
            StandbyBucket.ACTIVE, StandbyBucket.WORKING_SET, StandbyBucket.FREQUENT, StandbyBucket.EXEMPT -> Finding(Check.RECEPTOR_STANDBY_BUCKET, FindingStatus.OK, detail)
        }
    }

    private fun shellConditionFinding(condition: ShellCondition): Finding = when (condition) {
        ShellCondition.Paused -> Finding(Check.SHELL_RUNNING, FindingStatus.OK, "Receptor's connection is stopped while Receptor is paused")
        is ShellCondition.StartFailed -> Finding(Check.SHELL_RUNNING, FindingStatus.PROBLEM, "Receptor's connection couldn't start: ${condition.error}",
            "Open Receptor and restart it from Diagnostics.")
        ShellCondition.Starting, is ShellCondition.Silent -> shellNotReportedFinding(condition)
        is ShellCondition.NotRunning -> Finding(Check.SHELL_RUNNING, FindingStatus.PROBLEM, "Receptor's connection is not running; ${lastReport(condition.lastReportAgoMs)}",
            "Open Receptor and restart it from Diagnostics.")
        is ShellCondition.Reporting -> Finding(Check.SHELL_RUNNING, FindingStatus.OK, "Receptor's connection is running; ${lastReport(condition.lastReportAgoMs)}")
    }

    private fun shellNotReportedFinding(condition: ShellCondition): Finding {
        val ago = (condition as? ShellCondition.Silent)?.lastReportAgoMs
            ?: return Finding(Check.SHELL_RUNNING, FindingStatus.ATTENTION, "Receptor's connection hasn't reported since Receptor started",
                "Open Receptor once, then run this again.")
        return Finding(Check.SHELL_RUNNING, FindingStatus.ATTENTION, "Receptor's connection is running, but its ${lastReport(ago)}",
            "Android may have frozen it. Check its battery settings above.")
    }

    private fun lastReport(agoMs: Long) = "last report ${Times.toShortText(agoMs)} ago"

    private fun serviceFinding(check: Check, label: String, command: String, facts: ServiceFacts, screen: SettingsScreen): Finding = when {
        facts.isEnabled && facts.isBound -> Finding(check, FindingStatus.OK, "$label is on and running")
        facts.isEnabled -> Finding(check, FindingStatus.PROBLEM, "$label is on, but Android has stopped it",
            "Turn $label for Receptor off and on again. If it stops again, the phone's battery limits are stopping Receptor.", screen)
        else -> Finding(check, FindingStatus.ATTENTION, "$label is off, so $command won't work", "Turn it on for Receptor if you want $command.", screen)
    }

    private fun autostartFinding(vendor: Vendor): Finding = when (val a = vendor.autostart) {
        is Vendor.Autostart.NotLimited -> Finding(Check.AUTOSTART, FindingStatus.OK, a.detail)
        is Vendor.Autostart.CheckManually -> Finding(Check.AUTOSTART, FindingStatus.UNKNOWN, "Autostart can't be read on this phone; check it by hand", "${a.path}.", a.screen)
    }

    private fun childProcessFinding(limit: ChildProcessLimit): Finding = when (limit) {
        ChildProcessLimit.OFF -> Finding(Check.CHILD_PROCESSES, FindingStatus.OK, "Child process limit is off")
        ChildProcessLimit.LIMITED -> Finding(Check.CHILD_PROCESSES, FindingStatus.ATTENTION, "Android stops agents' programs past ${ChildProcessLimit.MAX_PROCESSES} child processes",
            "Developer options > Disable child process restrictions: turn it on.", SettingsScreen.DEVELOPER_OPTIONS)
        ChildProcessLimit.UNKNOWN -> Finding(Check.CHILD_PROCESSES, FindingStatus.UNKNOWN, "Receptor can't read the child process limit",
            "Developer options > Disable child process restrictions: check it is on.", SettingsScreen.DEVELOPER_OPTIONS)
    }
}
