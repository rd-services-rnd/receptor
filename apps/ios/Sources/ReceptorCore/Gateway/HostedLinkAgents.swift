import Foundation
import ReceptorProtocol

extension HostedLink {
    public func listAgents() async -> PhoneAgentsAnswer<[PhoneAgent]> {
        await askAboutAgents(PhoneAgentList.self, method: "GET", path: PhoneAgentsConstants.listPath).map(\.agents)
    }

    public func startAddition(agentId: String, replacing device: String?) async -> PhoneAgentsAnswer<PhoneAdditionTicket> {
        await askAboutAgents(
            PhoneAdditionTicket.self,
            method: "POST",
            path: Self.buildAgentPath(agentId, PhoneAgentsConstants.additionSuffix),
            fields: device.map { [PhoneAgentsConstants.replacesField: .string($0)] } ?? [:]
        )
    }

    public func finishAddition(agentId: String, ticket: String, location: String) async -> PhoneAgentsAnswer<String> {
        await askAboutAgents(
            AddedPhone.self,
            method: "POST",
            path: Self.buildAgentPath(agentId, PhoneAgentsConstants.finishSuffix),
            fields: [
                PhoneAgentsConstants.ticketField: .string(ticket),
                PhoneAgentsConstants.locationField: .string(location),
            ]
        ).map(\.device)
    }

    private static func buildAgentPath(_ agentId: String, _ suffix: String) -> String {
        "\(PhoneAgentsConstants.listPath)/\(AuthServer.formUrlEncode(agentId))\(suffix)"
    }

    private func askAboutAgents<Value: Decodable & Sendable>(
        _: Value.Type,
        method: String,
        path: String,
        fields: [String: JsonValue]? = nil
    ) async -> PhoneAgentsAnswer<Value> {
        guard let enrolment = await findEnrolment() else {
            return .lost
        }
        var headers = [("Authorization", Self.bearer(for: enrolment))]
        do {
            var body: String?
            if let fields {
                headers.append(("content-type", GatewayHttpReplyConstants.jsonContentType))
                body = String(decoding: try JsonValue.object(fields).toJsonData(), as: UTF8.self)
            }
            let answer = PhoneAgentsAnswer<Value>.parse(
                try await http.send(method: method, url: "\(base)\(path)", headers: headers, body: body)
            )
            if case .lost = answer { recordFailure("Phone agents reply unusable") }
            return answer
        } catch {
            recordFailure("Phone agents request failed")
            return .lost
        }
    }
}
