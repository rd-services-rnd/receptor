import Foundation
import ReceptorProtocol

extension PhoneHttpRouter {
    static let formNotReadable = "Body must be a form"
    static let metadataNotReadable = "Body must be a JSON object"

    func answerRegister(_ request: PhoneHttpRequest) async throws -> PhoneHttpResponse {
        guard request.bodySizeBytes <= GatewayBodyLimit.register.maxBytes else {
            return .buildTooLarge()
        }
        if let refusal = await authority.findRegistrationRefusal() {
            return try .json(status: refusal.status, body: refusal.body, headers: Self.noStoreHeaders)
        }
        switch ClientMetadataBody.parse(request.toBodyText(), recordInputFailure: recordInputFailure) {
        case .invalid:
            let reply = AuthServer.oauthError(status: 400, error: "invalid_client_metadata", description: Self.metadataNotReadable)
            return try .json(status: reply.status, body: reply.body)
        case .document(let metadata):
            let reply = await authority.register(metadata: metadata)
            return try .json(status: reply.status, body: reply.body, headers: Self.noStoreHeaders)
        }
    }

    func answerAuthorize(_ request: PhoneHttpRequest, base: String) async -> PhoneHttpResponse {
        let params = request.query
        func refuse(_ reason: ApprovalRefusal, _ message: String) -> PhoneHttpResponse {
            let response = Self.buildAuthorizeResponse(AuthServer.pageError(message))
            var headers = response.headers
            headers[DeviceSetsConstants.refusalHeader] = reason.rawValue
            return PhoneHttpResponse(status: response.status, headers: headers, body: response.body)
        }
        let approval: NamedApproval?
        if let value = request.findHeader(DeviceSetsConstants.approvalHeader) {
            guard request.source == .gateway, request.method == "GET",
                  let parsed = NamedApproval(value, state: params["state"]) else {
                return Self.buildAuthorizeResponse(AuthServer.pageError(AuthServer.incompleteLink))
            }
            guard parsed.isCurrent else { return refuse(.approvalExpired, AuthServer.incompleteLink) }
            guard await authority.available() else { return refuse(.paused, AuthServer.pairingClosed) }
            approval = parsed
        } else if request.source == .gateway {
            return refuse(.pairingClosed, AuthServer.pairingClosed)
        } else {
            approval = nil
        }
        func response(_ reply: AuthorizeReply) -> PhoneHttpResponse {
            if let approval, let message = reply.message {
                if !approval.isCurrent { return refuse(.approvalExpired, message) }
                return refuse(message == AuthServer.tooManyWaiting ? .overLimit : .clientUnreadable, message)
            }
            return Self.buildAuthorizeResponse(reply)
        }
        return response(await authorize(params: params, base: base, source: request.source, approval: approval))
    }

    public func authorizeOwnPhone(query: String, base: String) async -> AuthorizeReply {
        guard let params = GatewayInput.parseQuery(query) else {
            return AuthServer.pageError(AuthServer.incompleteLink)
        }
        return await authorize(params: params, base: base, source: .ownPhone, approval: nil)
    }

    func waitForOwner(pendingId: String) async -> AuthorizeReply {
        await authority.poll(pendingId: pendingId)
    }

    private func authorize(
        params: [String: String],
        base: String,
        source: SignInSource,
        approval: NamedApproval?
    ) async -> AuthorizeReply {
        let ask = { (clientMetadata: [String: JsonValue]?) in
            await self.authority.authorize(
                params: params,
                clientMetadata: clientMetadata,
                issuer: base,
                resource: Self.buildResource(base: base),
                source: source,
                approval: approval
            )
        }
        let initial = await ask(nil)
        guard case .metadataUrl(let url) = ClientIdInput.parse(params["client_id"]),
              initial == AuthServer.pageError(AuthServer.appNotSetUp) else {
            return initial
        }
        guard await authority.available() else {
            return AuthServer.pageError(AuthServer.pairingClosed)
        }
        guard let fetched = await metadata.fetch(url) else {
            return initial
        }
        return await ask(fetched)
    }

    func answerAuthorizeWait(_ request: PhoneHttpRequest) async -> PhoneHttpResponse {
        guard let id = request.query["id"] else {
            return Self.buildAuthorizeResponse(AuthServer.pageError(AuthServer.incompleteLink))
        }
        return Self.buildAuthorizeResponse(await authority.poll(pendingId: id))
    }

    func answerToken(_ request: PhoneHttpRequest, base: String) async throws -> PhoneHttpResponse {
        guard request.bodySizeBytes <= GatewayBodyLimit.token.maxBytes else {
            return .buildTooLarge()
        }
        guard let form = GatewayInput.parseQuery(request.toBodyText()) else {
            recordInputFailure("Invalid OAuth token form")
            let reply = AuthServer.oauthError(status: 400, error: "invalid_request", description: Self.formNotReadable)
            return try .json(status: reply.status, body: reply.body, headers: Self.noStoreHeaders)
        }
        let basic = try BasicCredentials.parse(
            request.findHeader("Authorization"),
            recordInputFailure: recordInputFailure
        )?.toPair()
        let reply = await authority.token(form: form, basic: basic, resource: Self.buildResource(base: base))
        var body = reply.body
        if request.source == .gateway, request.findHeader(DeviceSet.supportHeader) == DeviceSet.version,
           let ref = reply.connectionRef {
            body[DeviceSetsConstants.connectionRefField] = .string(ref)
        }
        return try .json(status: reply.status, body: body, headers: Self.noStoreHeaders)
    }

    public static func buildAuthorizeResponse(_ reply: AuthorizeReply) -> PhoneHttpResponse {
        if reply.message == AuthServer.tooManyWaiting {
            return .text(status: 429, body: AuthServer.tooManyWaiting)
        }
        switch reply.kind {
        case "redirect":
            if let location = reply.redirect {
                return .redirect(location: location)
            }
        case "pending":
            if let pendingId = reply.pendingId {
                return buildPendingPage(pendingId: pendingId, clientName: reply.clientName, matchNumber: reply.matchNumber)
            }
        default:
            break
        }
        return PhoneHttpPage.build(
            status: 400,
            title: PhoneHttpPage.failedTitle,
            bodyHtml: PhoneHttpPage.escape(reply.message ?? PhoneHttpPage.somethingWentWrong)
        )
    }

    private static func buildPendingPage(pendingId: String, clientName: String?, matchNumber: String?) -> PhoneHttpResponse {
        let name = PhoneHttpPage.escape(clientName ?? PhoneHttpPage.unknownApp)
        let match = matchNumber.flatMap { MatchNumber.isShowable($0) ? $0 : nil }.map {
            "</p><p>\(PhoneHttpPage.chooseNumber)</p><p class=\"match\">\(PhoneHttpPage.escape($0))"
        } ?? ""
        return PhoneHttpPage.build(
            status: 200,
            title: PhoneHttpPage.approveTitle,
            bodyHtml: "<b>\(name)</b> wants to connect.\(match)",
            refreshTo: "\(PhoneHttpRoute.authorizeWait.path)?id=\(AuthServer.formUrlEncode(pendingId))"
        )
    }
}
