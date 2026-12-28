import Foundation
import ReceptorProtocol

public struct PhoneHttpDashboardRoutes: Sendable {
    public static let unreadablePageText = "This Activity page request can't be read."
    public static let unreadableNarrowingText = "This narrowing can't be read."
    public static let unreadablePageEvent = "Invalid Activity page request"
    public static let unreadableNarrowingEvent = "Invalid remote narrowing"
    public static let unreadablePhoneEvent = "Remote narrowing refused: enrolled phone id unreadable"
    private static let badRequestStatus = 400
    private static let okStatus = 200

    private let readActivityPage: @Sendable (ActivityPageRequest) async -> ActivityPage
    private let narrowings: RemoteNarrowings
    private let recordInputFailure: FailureRecorder

    public init(
        readActivityPage: @escaping @Sendable (ActivityPageRequest) async -> ActivityPage,
        narrowings: RemoteNarrowings,
        recordInputFailure: @escaping FailureRecorder
    ) {
        self.readActivityPage = readActivityPage
        self.narrowings = narrowings
        self.recordInputFailure = recordInputFailure
    }

    func answerActivity(_ exchange: GatewayExchange) async throws {
        let request: ActivityPageRequest
        do {
            request = try ActivityPageRequest.parse(query: exchange.queryParameters())
        } catch {
            recordInputFailure(Self.unreadablePageEvent)
            return try await exchange.respond(Self.buildBadRequest(Self.unreadablePageText))
        }
        let page = await readActivityPage(request)
        try await exchange.respond(.json(status: Self.okStatus, body: page.toJson(), headers: PhoneHttpRouter.noStoreHeaders))
    }

    func answerNarrow(phone: EnrolledPhone, exchange: GatewayExchange) async throws {
        let body: String
        switch exchange.receiveBody(limit: .narrow) {
        case .tooLarge:
            return try await exchange.respond(.tooLarge)
        case .text(let text):
            body = text
        }
        let signed: SignedNarrowing
        do {
            signed = try SignedNarrowing.parse(jsonData: Data(body.utf8))
        } catch {
            recordInputFailure(Self.unreadableNarrowingEvent)
            return try await exchange.respond(Self.buildBadRequest(Self.unreadableNarrowingText))
        }
        let result = await applyNarrowing(signed, phone: phone)
        try await exchange.respond(
            .json(
                status: Self.okStatus,
                body: [NarrowingResult.resultField: .string(result.rawValue)],
                headers: PhoneHttpRouter.noStoreHeaders
            )
        )
    }

    private func applyNarrowing(_ signed: SignedNarrowing, phone: EnrolledPhone) async -> NarrowingResult {
        switch phone {
        case .known(let phoneId):
            return await narrowings.verifyAndApply(phoneId: phoneId, signed: signed)
        case .unreadable:
            recordInputFailure(Self.unreadablePhoneEvent)
            return .refused
        }
    }

    private static func buildBadRequest(_ text: String) -> GatewayHttpReply {
        .text(
            status: badRequestStatus,
            contentType: GatewayHttpReplyConstants.textContentType,
            body: text,
            headers: PhoneHttpRouter.noStoreHeaders
        )
    }
}
