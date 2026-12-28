import ReceptorProtocol

public struct DoctorReport: Sendable, Equatable {
    static let vendor = "apple"
    static let manufacturer = "Apple"

    private let device: DoctorDevice
    private let findings: [DoctorFinding]

    public init(_ facts: DoctorFacts) {
        device = facts.device
        findings = DoctorRules.listFindings(facts)
    }

    public var fields: [(key: String, value: JsonValue)] {
        [
            ("vendor", .string(Self.vendor)),
            ("manufacturer", .string(Self.manufacturer)),
            ("model", .string(device.model)),
            ("ios", .string(device.systemVersion)),
            ("receptor", .string(device.receptorVersion)),
            ("findings", .array(findings.map(Self.toJson))),
        ] + DoctorStatus.allCases.map { ($0.rawValue, .int(Int64(count($0)))) }
    }

    public func toText() -> String {
        var lines = ["Receptor doctor", "Phone: \(Self.manufacturer) \(device.model)", ""]
        for finding in findings {
            lines.append("[\(finding.status.rawValue)] \(finding.detail)")
            if let advice = finding.advice {
                lines.append("  Fix: \(advice)")
            }
        }
        lines.append("")
        lines.append(DoctorStatus.allCases.map { "\(count($0)) \($0.rawValue)" }.joined(separator: ", "))
        return lines.joined(separator: "\n") + "\n"
    }

    private func count(_ status: DoctorStatus) -> Int {
        findings.count { $0.status == status }
    }

    private static func toJson(_ finding: DoctorFinding) -> JsonValue {
        var fields: [String: JsonValue] = [
            "check": .string(finding.check.rawValue),
            "status": .string(finding.status.rawValue),
            "detail": .string(finding.detail),
        ]
        fields["advice"] = finding.advice.map(JsonValue.string)
        return .object(fields)
    }
}
