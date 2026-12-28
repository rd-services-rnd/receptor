public enum DoctorRules {
    public static func listFindings(_ facts: DoctorFacts) -> [DoctorFinding] {
        let noun = facts.device.noun
        return [
            DoctorFinding(.ios, .ok, "\(facts.device.system) \(facts.device.systemVersion), Receptor \(facts.device.receptorVersion)"),
            buildLink(facts.link, noun: noun),
            buildBackgroundRefresh(facts.backgroundRefresh),
            buildLowPower(isOn: facts.isLowPowerOn),
            buildNotifications(facts.notifications),
            buildApproval(canApprove: facts.canApprove),
        ] + listAccess(facts.accessOff) + [buildActivity(isIntact: facts.isActivityIntact)]
    }

    private static func buildLink(_ link: LinkReading, noun: String) -> DoctorFinding {
        switch link {
        case .linked:
            DoctorFinding(.link, .ok, "This \(noun) is linked to Receptor's address")
        case .notLinked:
            DoctorFinding(.link, .problem, "This \(noun) isn't linked any more, so agents can't reach it", advice: "Open Receptor and link it again.")
        case .noAddress:
            DoctorFinding(.link, .attention, "This \(noun) isn't signed in to a Receptor address", advice: "Open Receptor and sign in.")
        case .unknown:
            DoctorFinding(.link, .unknown, "Receptor hasn't heard from its address since it started", advice: "Open Receptor while the \(noun) is online.")
        }
    }

    private static func buildBackgroundRefresh(_ refresh: BackgroundRefresh) -> DoctorFinding {
        switch refresh {
        case .on:
            DoctorFinding(.backgroundRefresh, .ok, "Background App Refresh is on")
        case .off:
            DoctorFinding(
                .backgroundRefresh,
                .problem,
                "Background App Refresh is off, so agents can reach Receptor only while it is open",
                advice: "Settings > General > Background App Refresh: turn it on, and turn on Receptor in the list."
            )
        case .restricted:
            DoctorFinding(
                .backgroundRefresh,
                .problem,
                "Background App Refresh is restricted, so agents can reach Receptor only while it is open",
                advice: "Screen Time or a device profile sets this."
            )
        }
    }

    private static func buildLowPower(isOn: Bool) -> DoctorFinding {
        guard isOn else {
            return DoctorFinding(.lowPower, .ok, "Low Power Mode is off")
        }
        return DoctorFinding(
            .lowPower,
            .attention,
            "Low Power Mode is on, so iOS may not wake Receptor for a request",
            advice: "Settings > Battery: turn off Low Power Mode, or keep Receptor open."
        )
    }

    private static func buildNotifications(_ access: IosAccess) -> DoctorFinding {
        switch access {
        case .granted:
            DoctorFinding(.notifications, .ok, "Notifications are allowed")
        case .notAsked:
            DoctorFinding(.notifications, .attention, "iOS hasn't asked about notifications yet", advice: "Open Receptor once.")
        default:
            DoctorFinding(
                .notifications,
                .problem,
                "Notifications are off, so requests show only while Receptor is open",
                advice: "Settings > Apps > Receptor > Notifications: allow them."
            )
        }
    }

    private static func buildApproval(canApprove: Bool) -> DoctorFinding {
        guard !canApprove else {
            return DoctorFinding(.approval, .ok, "Face ID or Touch ID is ready to approve requests")
        }
        return DoctorFinding(
            .approval,
            .problem,
            "Face ID or Touch ID isn't ready, so nothing can be approved",
            advice: "Set it up in Settings and allow it for Receptor. If it is locked, unlock with the passcode."
        )
    }

    private static func listAccess(_ off: [IosAbility]) -> [DoctorFinding] {
        guard !off.isEmpty else {
            return [DoctorFinding(.iosAccess, .ok, "iOS has refused none of the abilities that are on")]
        }
        return off.map {
            DoctorFinding(
                .iosAccess,
                .problem,
                "\($0.label) is on in Receptor, but iOS access is off",
                advice: "Settings > Apps > Receptor: allow \($0.label)."
            )
        }
    }

    private static func buildActivity(isIntact: Bool) -> DoctorFinding {
        guard !isIntact else {
            return DoctorFinding(.activity, .ok, "Activity's record hasn't been altered")
        }
        return DoctorFinding(
            .activity,
            .problem,
            "Activity's record was altered, so some entries may be wrong or missing",
            advice: "Open Receptor and check Activity."
        )
    }
}
