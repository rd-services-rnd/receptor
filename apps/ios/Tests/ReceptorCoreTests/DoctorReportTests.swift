import ReceptorProtocol
import Testing
@testable import ReceptorCore

struct DoctorReportTests {
    private static let device = DoctorDevice(model: "iPhone18,1", noun: "phone", system: "iOS", systemVersion: "26.2", receptorVersion: "1.2.0")

    private static func build(
        link: LinkReading = .linked,
        backgroundRefresh: BackgroundRefresh = .on,
        isLowPowerOn: Bool = false,
        notifications: IosAccess = .granted,
        canApprove: Bool = true,
        accessOff: [IosAbility] = [],
        isActivityIntact: Bool = true
    ) -> DoctorFacts {
        DoctorFacts(
            device: device,
            link: link,
            backgroundRefresh: backgroundRefresh,
            isLowPowerOn: isLowPowerOn,
            notifications: notifications,
            canApprove: canApprove,
            accessOff: accessOff,
            isActivityIntact: isActivityIntact
        )
    }

    private static func findStatus(_ check: DoctorCheck, _ facts: DoctorFacts) -> DoctorStatus? {
        DoctorRules.listFindings(facts).first { $0.check == check }?.status
    }

    @Test func printsOneShareableReport() {
        let facts = Self.build(backgroundRefresh: .off, isLowPowerOn: true, accessOff: [.contacts])

        #expect(DoctorReport(facts).toText() == """
        Receptor doctor
        Phone: Apple iPhone18,1

        [ok] iOS 26.2, Receptor 1.2.0
        [ok] This phone is linked to Receptor's address
        [problem] Background App Refresh is off, so agents can reach Receptor only while it is open
          Fix: Settings > General > Background App Refresh: turn it on, and turn on Receptor in the list.
        [attention] Low Power Mode is on, so iOS may not wake Receptor for a request
          Fix: Settings > Battery: turn off Low Power Mode, or keep Receptor open.
        [ok] Notifications are allowed
        [ok] Face ID or Touch ID is ready to approve requests
        [problem] Contacts is on in Receptor, but iOS access is off
          Fix: Settings > Apps > Receptor: allow Contacts.
        [ok] Activity's record hasn't been altered

        5 ok, 1 attention, 2 problem, 0 unknown

        """)
    }

    @Test func jsonKeepsAndroidsShape() throws {
        let fields = DoctorReport(Self.build(canApprove: false)).fields
        #expect(fields.map(\.key) == [
            "vendor", "manufacturer", "model", "ios", "receptor", "findings", "ok", "attention", "problem", "unknown",
        ])
        guard case .array(let findings) = fields.first(where: { $0.key == "findings" })?.value else {
            Issue.record("findings is a list")
            return
        }
        #expect(Set(findings.compactMap(\.objectValue).flatMap(\.keys)) == ["check", "status", "detail", "advice"])
        #expect(fields.first { $0.key == "problem" }?.value == .int(1))
    }

    @Test(arguments: [
        (LinkReading.linked, DoctorStatus.ok), (.notLinked, .problem), (.noAddress, .attention), (.unknown, .unknown),
    ])
    func theLinkIsReported(link: LinkReading, status: DoctorStatus) {
        #expect(Self.findStatus(.link, Self.build(link: link)) == status)
    }

    @Test func eachFaultHasItsOwnStatus() {
        #expect(Self.findStatus(.backgroundRefresh, Self.build(backgroundRefresh: .restricted)) == .problem)
        #expect(Self.findStatus(.notifications, Self.build(notifications: .denied)) == .problem)
        #expect(Self.findStatus(.notifications, Self.build(notifications: .notAsked)) == .attention)
        #expect(Self.findStatus(.approval, Self.build(canApprove: false)) == .problem)
        #expect(Self.findStatus(.activity, Self.build(isActivityIntact: false)) == .problem)
    }

    @Test func everythingButOkSaysHowToFixIt() {
        let facts = Self.build(
            link: .unknown, backgroundRefresh: .restricted, isLowPowerOn: true, notifications: .denied,
            canApprove: false, accessOff: [.photos, .motion], isActivityIntact: false
        )
        let findings = DoctorRules.listFindings(facts)
        #expect(findings.count(where: { $0.check == .iosAccess }) == 2)
        for finding in findings {
            #expect((finding.advice == nil) == (finding.status == .ok), "\(finding.check)")
        }
    }
}
