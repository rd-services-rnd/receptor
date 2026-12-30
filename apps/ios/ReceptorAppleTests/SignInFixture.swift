import Foundation
@testable import Receptor
@testable import ReceptorCore
import ReceptorProtocol
import Testing

@MainActor
final class SignInFixture {
    static let verifier = String(repeating: "a", count: 50)

    private let model: OwnerModel
    private let authority: AuthServer
    private let pendings: AsyncStream<PendingAuthorization>

    init(model: OwnerModel) {
        self.model = model
        let pairing = PairingWindow(clock: model.clock)
        pairing.hold()
        let (pendings, sink) = AsyncStream.makeStream(of: PendingAuthorization.self)
        self.pendings = pendings
        authority = AuthServer(
            store: model.oauthStore,
            clock: model.clock,
            onPending: { sink.yield($0) },
            onRemoved: { [model] in model.handleRemoval($0) },
            onReplaced: { [model] in model.handleReplacement($0) },
            ids: SystemIds.build(),
            recordInputFailure: { _ in },
            pairing: pairing
        )
        model.authority = authority
    }

    func registerClient() async throws -> String {
        let reply = await authority.register(metadata: [
            "client_name": .string("Claude"),
            "redirect_uris": .array([.string("http://localhost:5555/callback")]),
        ])
        return try #require(reply.body["client_id"]?.stringValue)
    }

    func askToSignIn(client: String) async throws -> PendingAuthorization {
        _ = await authority.authorize(params: [
            "client_id": client,
            "redirect_uri": "http://localhost:5555/callback",
            "response_type": "code",
            "code_challenge": OAuthCrypto.sha256Base64Url(Self.verifier),
            "code_challenge_method": "S256",
        ], clientMetadata: nil, issuer: "https://phone.example", resource: "https://phone.example/mcp", source: .gateway)
        let pending = try #require(await pendings.first { @Sendable _ in true })
        model.showSignIn(pending)
        return pending
    }

    func redeem(pending: PendingAuthorization, verifier: String) async throws -> AuthReply {
        let redirect = try #require(await authority.poll(pendingId: pending.id).redirect)
        let code = try #require(URLComponents(string: redirect)?.queryItems?.first { $0.name == "code" }?.value)
        return await authority.token(
            form: [
                "grant_type": "authorization_code",
                "code": code,
                "client_id": pending.clientId,
                "code_verifier": verifier,
            ],
            basic: nil,
            resource: "https://phone.example/mcp"
        )
    }

    func redeemThroughRelay(pending: PendingAuthorization) async throws -> ConnectionRef {
        #expect(try await redeem(pending: pending, verifier: Self.verifier).status == 200)
        model.checkSignInCompletion()
        let id = try #require(model.approvedSignIn?.connectionId)
        return try #require(model.oauthStore.findConnection(id: id)?.hostedRef)
    }

    func finish(pending: PendingAuthorization) async throws {
        model.markConnectionReady(try await redeemThroughRelay(pending: pending))
    }
}
