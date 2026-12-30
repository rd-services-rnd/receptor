import Foundation
import ReceptorProtocol

public struct HostedEnrolment: Equatable, Hashable, Sendable, Codable {
    public let control: String
    public let id: String
    public let secret: String
    public let host: String

    public init(control: String, id: String, secret: String, host: String) {
        self.control = control
        self.id = id
        self.secret = secret
        self.host = host
    }
}

public enum HostedEnrolPass: Equatable, Sendable {
    case none
    case signIn(GatewaySignIn.Granted)

    private static let kindKey = "kind"
    private static let gatewayKind = "gateway"
    private static let grantKey = "grant"
    private static let verifierKey = "verifier"

    public func toEnrolFields() -> [String: JsonValue]? {
        switch self {
        case .none:
            return nil
        case .signIn(let granted):
            return [
                Self.kindKey: .string(Self.gatewayKind),
                Self.grantKey: .string(granted.grant.value),
                Self.verifierKey: .string(granted.verifier),
                PhoneAgentsConstants.joinsAgentsField: .bool(true),
            ]
        }
    }

    public static func ofSignIn(_ signIn: GatewaySignIn) -> HostedEnrolPass {
        if case .granted(let granted) = signIn {
            return .signIn(granted)
        }
        return .none
    }
}

public enum HostedEnrolmentError: Error, Equatable, Sendable {
    case signInRefused
    case failed(ownerText: String)

    public var ownerText: String {
        switch self {
        case .signInRefused:
            HostedEnrolmentReply.signInAgainText
        case .failed(let ownerText):
            ownerText
        }
    }
}

public enum HostedEnrolmentReply {
    public static let signInAgainText = "Sign in again to get your Receptor address."
    public static let notAcceptedText = "Receptor's servers didn't accept the sign-in"
    public static let notSetUpText = "Receptor's servers couldn't set up your address"

    private static let signInErrors: Set<String> = ["sign_in_again", "sign_in_required"]
    private static let httpOk = 200
    private static let httpForbidden = 403

    public static func parse(status: Int, text: String, control: String) throws -> HostedEnrolment {
        let isForbidden = status == httpForbidden
        if isForbidden,
           let error = findErrorLeavingUnreadableToStatus(text),
           signInErrors.contains(error) {
            throw HostedEnrolmentError.signInRefused
        }
        guard status == httpOk else {
            throw HostedEnrolmentError.failed(ownerText: isForbidden ? notAcceptedText : notSetUpText)
        }
        guard let fields = try? JsonValue.parseData(Data(text.utf8)).objectValue,
              let id = fields["id"]?.stringValue,
              let secret = fields["secret"]?.stringValue,
              let host = fields["host"]?.stringValue else {
            throw HostedEnrolmentError.failed(ownerText: notSetUpText)
        }
        return HostedEnrolment(control: control, id: id, secret: secret, host: host)
    }

    private static func findErrorLeavingUnreadableToStatus(_ text: String) -> String? {
        guard let fields = try? JsonValue.parseData(Data(text.utf8)).objectValue else {
            return nil
        }
        return fields["error"]?.stringValue
    }
}

public enum EnrolledPhone: Equatable, Sendable {
    case known(RelayPhoneId)
    case unreadable

    public static func parse(id: String, recordFailure: FailureRecorder) -> EnrolledPhone {
        do {
            return .known(try RelayPhoneId.parse(id))
        } catch {
            recordFailure("Hosted enrolment id unreadable")
            return .unreadable
        }
    }
}
