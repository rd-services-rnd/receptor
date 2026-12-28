import Foundation
import ReceptorCore
import Testing
@testable import Receptor

private actor RegistrationRequest: GatewayHttpPort {
    private(set) var method: String?
    private(set) var url: String?
    private(set) var body: String?

    func send(method: String, url: String, headers: [(String, String)], body: String?) async throws -> GatewayHttpResponse {
        self.method = method
        self.url = url
        self.body = body
        return GatewayHttpResponse(status: 204, body: "")
    }
}

struct PushEnvironmentTests {
    @Test(arguments: ["development", "production"])
    func registrationSendsTheBuildEnvironment(_ setting: String) async throws {
        let request = RegistrationRequest()
        let phone = HostedEnrolment(control: "relay.example", id: "phone", secret: "test", host: "phone.example")
        let registrar = PushTokenRegistrar(
            http: request,
            enrolments: InMemoryEnrolmentStore(enrolment: phone),
            controlBase: "https://relay.example",
            bundleId: "app.receptor.ios",
            environment: PushTokenRegistrar.environment(for: setting)
        )
        let token = Data(repeating: 1, count: 32)
        #expect(await registrar.send(deviceToken: token) == .registered)
        #expect(await request.method == "PUT")
        #expect(await request.url == "https://relay.example/v1/phone/push-token")
        let body = try #require(await request.body)
        let fields = try JSONDecoder().decode([String: String].self, from: Data(body.utf8))
        #expect(fields["apnsEnv"] == (setting == "production" ? "production" : "sandbox"))
        #expect(fields["apnsToken"] == PushTokenRegistrar.toHex(token))
    }
}
