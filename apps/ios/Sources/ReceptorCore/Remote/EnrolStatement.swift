import Foundation

public enum EnrolStatement {
    private static let purpose = "enrol"

    public static func build(challenge: String, grant: GatewayGrant, account: GatewayAccount) -> Data {
        RelayStatement.build(purpose: purpose, fields: [challenge, grant.value, account.value])
    }
}
