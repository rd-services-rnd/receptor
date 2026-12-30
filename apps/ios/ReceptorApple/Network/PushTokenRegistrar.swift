import Foundation
import ReceptorCore

enum PushTokenSendOutcome: Sendable, Equatable {
    case registered
    case notEnrolled
    case invalidToken
    case unknownPhone
    case rejected
    case refused(status: Int)
    case unreachable
}

enum PushTokenDeleteOutcome: Sendable, Equatable {
    case deleted
    case notEnrolled
    case unknownPhone
    case refused(status: Int)
    case unreachable
}

struct PushTokenRegistrar: Sendable {
    typealias ApnsEnvironment = PushWakeOpenWireNames.ProvisionalApnsEnvironment

    private let kind: PushTokenKind
    private let http: any GatewayHttpPort
    private let enrolments: any GatewayEnrolmentStore
    private let controlBase: String
    private let bundleId: String
    private let environment: ApnsEnvironment?

    static func environment(for entitlement: String?) -> ApnsEnvironment? {
        switch entitlement {
        case "development": .sandbox
        case "production": .production
        default: nil
        }
    }

    init(
        kind: PushTokenKind = .device,
        http: any GatewayHttpPort,
        enrolments: any GatewayEnrolmentStore,
        controlBase: String,
        bundleId: String,
        environment: ApnsEnvironment?
    ) {
        self.kind = kind
        self.http = http
        self.enrolments = enrolments
        self.controlBase = controlBase
        self.bundleId = bundleId
        self.environment = environment
    }

    func send(_ token: Data) async -> PushTokenSendOutcome {
        guard let enrolment = await enrolments.findEnrolment() else {
            return .notEnrolled
        }
        guard let environment, let registration = PushTokenRegistration.parse(
            kind: kind,
            apnsTokenHex: Self.toHex(token),
            environment: environment,
            bundleId: bundleId
        ) else {
            AppLog.record(.pushTokenInvalid, code: token.count)
            return .invalidToken
        }
        let body: String
        do {
            body = try Self.buildBody(registration)
        } catch {
            AppLog.record(.pushTokenBodyUnwritable)
            return .invalidToken
        }
        do {
            let response = try await http.send(
                method: PushWakeOpenWireNames.ProvisionalEndpoint.registerPushTokenMethod,
                url: controlBase + kind.path,
                headers: [
                    (HttpNames.Header.authorization, HostedLink.bearer(for: enrolment)),
                    (HttpNames.Header.contentType, GatewayHttpReplyConstants.jsonContentType),
                ],
                body: body
            )
            let outcome = Self.toOutcome(status: response.status)
            if outcome != .registered, !isMissingOnOlderRelay(response.status) {
                AppLog.record(.pushTokenRefused, code: response.status)
            }
            return outcome
        } catch {
            AppLog.record(.pushTokenSendFailed)
            return .unreachable
        }
    }

    func delete() async -> PushTokenDeleteOutcome {
        guard let enrolment = await enrolments.findEnrolment() else {
            return .notEnrolled
        }
        do {
            let response = try await http.send(
                method: PushWakeOpenWireNames.ProvisionalEndpoint.unregisterPushTokenMethod,
                url: controlBase + kind.path,
                headers: [(HttpNames.Header.authorization, HostedLink.bearer(for: enrolment))],
                body: nil
            )
            let outcome = Self.toDeleteOutcome(status: response.status)
            if outcome != .deleted, !isMissingOnOlderRelay(response.status) {
                AppLog.record(.pushTokenDeleteRefused, code: response.status)
            }
            return outcome
        } catch {
            AppLog.record(.pushTokenDeleteFailed)
            return .unreachable
        }
    }

    private func isMissingOnOlderRelay(_ status: Int) -> Bool {
        kind == .activity && status == HttpNames.Status.notFound
    }

    static func toHex(_ token: Data) -> String {
        token.map { String(format: "%02x", $0) }.joined()
    }

    static func buildBody(_ registration: PushTokenRegistration) throws -> String {
        String(decoding: try JsonValue.object(registration.toJsonObject()).toJsonData(), as: UTF8.self)
    }

    static func toOutcome(status: Int) -> PushTokenSendOutcome {
        switch status {
        case 200..<300: .registered
        case HttpNames.Status.unauthorized: .unknownPhone
        case HttpNames.Status.badRequest: .rejected
        default: .refused(status: status)
        }
    }

    static func toDeleteOutcome(status: Int) -> PushTokenDeleteOutcome {
        switch status {
        case HttpNames.Status.ok, HttpNames.Status.noContent: .deleted
        case HttpNames.Status.unauthorized: .unknownPhone
        default: .refused(status: status)
        }
    }
}
