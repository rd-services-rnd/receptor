import Foundation

extension HostedLink {
    public func giveUp(request: String?, deviceNoun: String = "phone") async {
        await stop(historyReason: .signedOut)
        let enrolment = await findEnrolment()
        let ok: Bool
        if let enrolment {
            ok = await Self.giveUpEnrolment(
                enrolment,
                store: store,
                request: request,
                base: base,
                clock: clock,
                http: http,
                recordFailure: recordFailure
            )
        } else {
            ok = await Self.saveNoEnrolmentGiveUp(store: store, request: request, clock: clock)
        }
        setState(ok ? .givenUp : .failed(message: Self.giveUpFailedText(deviceNoun: deviceNoun)))
    }

    public func createLinkCode() async -> GatewayLinkCode {
        guard let enrolment = await findEnrolment() else {
            recordFailure("Gateway link code asked before enrolment")
            return .failed
        }
        do {
            let response = try await http.send(
                method: "POST",
                url: "\(base)\(GatewayLinkCode.path)",
                headers: [("Authorization", Self.bearer(for: enrolment))],
                body: nil
            )
            let parsed = GatewayLinkCode.parseReply(status: response.status, body: response.body)
            if parsed == .failed {
                recordFailure("Gateway link code reply unusable")
            }
            return parsed
        } catch is CancellationError {
            return .failed
        } catch {
            recordFailure("Gateway link code request failed")
            return .failed
        }
    }

    public static func giveUpWithoutLink(
        store: any GatewayEnrolmentStore,
        request: String?,
        clock: any Clock,
        http: any GatewayHttpPort,
        recordFailure: FailureRecorder
    ) async -> Bool {
        guard let enrolment = await store.findEnrolment() else {
            return await saveNoEnrolmentGiveUp(store: store, request: request, clock: clock)
        }
        return await giveUpEnrolment(
            enrolment,
            store: store,
            request: request,
            base: controlBase(for: enrolment.control),
            clock: clock,
            http: http,
            recordFailure: recordFailure
        )
    }

    public static func acknowledgeGiveUp(
        store: any GatewayEnrolmentStore,
        seenAtMs: Int64?
    ) async {
        if await store.findGiveUp()?.isSeen(by: seenAtMs) == true {
            await store.deleteGiveUp()
        }
    }

    public static func bearer(for enrolment: HostedEnrolment) -> String {
        "Bearer \(enrolment.id).\(enrolment.secret)"
    }

    static func normalizeControl(_ control: String) -> String {
        var trimmed = control.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("https://") {
            trimmed = String(trimmed.dropFirst("https://".count))
        }
        while trimmed.hasSuffix("/") {
            trimmed.removeLast()
        }
        return trimmed
    }

    public static func controlBase(for control: String) -> String {
        let cleaned = normalizeControl(control)
        return cleaned.contains("://") ? cleaned : "https://\(cleaned)"
    }

    static func webSocketUrl(for base: String) -> String {
        if let range = base.range(of: "http") {
            return base.replacingCharacters(in: range, with: "ws") + "/v1/phone"
        }
        return base + "/v1/phone"
    }

    private static func saveNoEnrolmentGiveUp(
        store: any GatewayEnrolmentStore,
        request: String?,
        clock: any Clock
    ) async -> Bool {
        await store.saveGiveUp(
            HostedGiveUpReport(atMs: clock.nowMs(), request: request, result: .done)
        )
        return true
    }

    private static func giveUpEnrolment(
        _ enrolment: HostedEnrolment,
        store: any GatewayEnrolmentStore,
        request: String?,
        base: String,
        clock: any Clock,
        http: any GatewayHttpPort,
        recordFailure: FailureRecorder
    ) async -> Bool {
        let status: Int?
        do {
            let response = try await http.send(
                method: "DELETE",
                url: "\(base)/v1/phone",
                headers: [("Authorization", bearer(for: enrolment))],
                body: nil
            )
            status = response.status
        } catch {
            recordFailure("Hosted address give-up failed")
            status = nil
        }
        if status == 204 || status == 401 {
            await store.forgetEnrolment(
                report: HostedGiveUpReport(atMs: clock.nowMs(), request: request, result: .done)
            )
            return true
        }
        await store.saveGiveUp(
            HostedGiveUpReport(atMs: clock.nowMs(), request: request, result: .failed)
        )
        return false
    }
}
