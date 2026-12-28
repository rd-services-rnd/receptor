import Foundation

public enum RelayStatement {
    private static let label = "receptor-relay-v1"
    private static let lineSeparator = "\n"

    public static func build(purpose: String, fields: [String]) -> Data {
        let lines = [label, purpose] + fields
        return Data(lines.joined(separator: lineSeparator).utf8)
    }
}

public enum NarrowStatement {
    private static let purpose = "narrow"

    public static func build(
        phoneId: RelayPhoneId,
        seq: Int64,
        narrowing: RemoteNarrowing
    ) -> Data {
        RelayStatement.build(
            purpose: purpose,
            fields: [
                phoneId.value,
                String(seq),
                narrowing.kind.rawValue,
                narrowing.toRefText(),
            ]
        )
    }
}
