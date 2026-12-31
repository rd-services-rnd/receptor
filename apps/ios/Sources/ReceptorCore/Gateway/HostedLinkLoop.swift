import Foundation

extension HostedLink {
    func runLoop(generation: UInt64) async {
        backoffMs = initialBackoffMs
        while !Task.isCancelled && generation == loopGeneration {
            pendingSignalWhileWaiting = false
            isConnected = false
            retryOnFailure = false
            cancelledForReconnect = false
            isAttemptingConnectOrEnrol = true

            do {
                let enrolment = try await resolveEnrolment()
                guard generation == loopGeneration, !Task.isCancelled else {
                    if generation == loopGeneration {
                        isAttemptingConnectOrEnrol = false
                    }
                    return
                }
                guard let enrolment else {
                    isAttemptingConnectOrEnrol = false
                    setState(.off)
                    loopTask = nil
                    return
                }
                let outcome = await runSessionTask(enrolment: enrolment, generation: generation)
                guard generation == loopGeneration, !Task.isCancelled else {
                    if generation == loopGeneration {
                        isAttemptingConnectOrEnrol = false
                    }
                    return
                }
                isAttemptingConnectOrEnrol = false
                if case .closed(let isDeletedByRelay) = outcome, isDeletedByRelay {
                    await forgetAddressDeletedElsewhere()
                    loopTask = nil
                    return
                }
                if case .unauthorizedHandshake = outcome {
                    recordFailure("Hosted connection failed")
                    await forgetAddressDeletedElsewhere()
                    loopTask = nil
                    return
                }
                if cancelledForReconnect {
                    backoffMs = initialBackoffMs
                    continue
                }
                switch outcome {
                case .closed, .cancelled:
                    setState(.failed(message: Self.closedByServersText))
                case .failed(let error):
                    recordFailure("Hosted connection failed")
                    setState(.failed(message: HostedFailureText.describe(error)))
                case .unauthorizedHandshake:
                    break
                }
            } catch is CancellationError {
                if generation == loopGeneration {
                    isAttemptingConnectOrEnrol = false
                }
                return
            } catch HostedEnrolmentError.signInRefused {
                guard generation == loopGeneration else {
                    return
                }
                isAttemptingConnectOrEnrol = false
                recordFailure("Hosted enrolment sign-in refused")
                setState(.failed(message: HostedEnrolmentReply.signInAgainText, isSignInRefused: true))
                loopTask = nil
                return
            } catch {
                guard generation == loopGeneration else {
                    return
                }
                isAttemptingConnectOrEnrol = false
                recordFailure("Hosted connection failed")
                setState(.failed(message: HostedFailureText.describe(error)))
            }

            if reconnect == .onDemand {
                loopTask = nil
                return
            }
            if cancelledForReconnect || retryOnFailure || pendingSignalWhileWaiting {
                pendingSignalWhileWaiting = false
                backoffMs = initialBackoffMs
                continue
            }
            let wokeBySignal = await awaitBackoffOrSignal(milliseconds: backoffMs)
            backoffMs = wokeBySignal ? initialBackoffMs : min(backoffMs * 2, maxBackoffMs)
        }
    }

    private func resolveEnrolment() async throws -> HostedEnrolment? {
        if let stored = await findEnrolment() {
            return stored
        }
        if case .none = pass {
            return nil
        }
        isEnrolling = true
        defer { isEnrolling = false }
        let enrolled = try await enrol()
        await store.saveEnrolment(enrolled)
        return enrolled
    }

    private func runSessionTask(enrolment: HostedEnrolment, generation: UInt64) async -> SessionOutcome {
        let task = Task { () -> SessionOutcome in
            await self.performSession(enrolment: enrolment, generation: generation)
        }
        activeSessionTask = task
        let outcome = await task.value
        if generation == loopGeneration {
            activeSessionTask = nil
        }
        return outcome
    }

    private func performSession(enrolment: HostedEnrolment, generation: UInt64) async -> SessionOutcome {
        guard generation == loopGeneration, !Task.isCancelled else {
            return .cancelled
        }
        ready = true
        setState(.connecting)
        do {
            let headers = [("Authorization", Self.bearer(for: enrolment))] + socketHeaders.toPairs()
            let session = try await webSocket.connect(
                url: Self.webSocketUrl(for: base),
                headers: headers,
                pingIntervalMs: pingIntervalMs
            )
            if Task.isCancelled || generation != loopGeneration {
                await session.close(code: Self.cancelledCloseCode, reason: Self.cancelledCloseReason)
                return .cancelled
            }
            activeSession = session
            openedAt = .now
            gateway.recordConnection?(.socketOpened(clockSkewMs: session.clockSkewMs))
            backoffMs = initialBackoffMs
            isConnected = true
            retryOnFailure = false
            setState(.asleep(host: enrolment.host, isLinked: isLinked))
            await sendPendingEndings()
            let phone = EnrolledPhone.parse(id: enrolment.id, recordFailure: recordFailure)
            return await receiveSessionLoop(session: session, phone: phone, generation: generation)
        } catch is CancellationError {
            return .cancelled
        } catch GatewayWebSocketError.unauthorizedHandshake {
            return .unauthorizedHandshake
        } catch {
            return .failed(error)
        }
    }

    private func receiveSessionLoop(
        session: any GatewayWebSocketSession,
        phone: EnrolledPhone,
        generation: UInt64
    ) async -> SessionOutcome {
        defer {
            if generation == loopGeneration {
                recordClose(Task.isCancelled ? .stopped : .relayClosed)
                activeSession = nil
                isConnected = false
            }
        }
        do {
            while !Task.isCancelled && generation == loopGeneration {
                guard let event = try await session.receive() else {
                    await cleanupSessionResources(generation: generation)
                    return (Task.isCancelled || generation != loopGeneration) ? .cancelled : .closed(isDeletedByRelay: false)
                }
                switch event {
                case .frame(let frame):
                    guard generation == loopGeneration, !Task.isCancelled else { break }
                    await handleFrame(frame, phone: phone, session: session)
                case .closed(let code, _):
                    if generation == loopGeneration { recordClose(Self.remoteReason(code: code), code: code) }
                    await cleanupSessionResources(generation: generation)
                    return .closed(isDeletedByRelay: code == Self.relayDeletedCloseCode)
                }
            }
            await cleanupSessionResources(generation: generation)
            return .cancelled
        } catch is CancellationError {
            await cleanupSessionResources(generation: generation)
            return .cancelled
        } catch {
            if generation == loopGeneration {
                recordClose(session.lostNetwork ? .networkLost : .failed)
            }
            await cleanupSessionResources(generation: generation)
            return .failed(error)
        }
    }

    private func cleanupSessionResources(generation: UInt64) async {
        if generation == loopGeneration {
            await gateway.cancelAll()
            setRoute(nil)
        }
    }

    private func handleFrame(
        _ frame: GatewayFrame,
        phone: EnrolledPhone,
        session: any GatewayWebSocketSession
    ) async {
        let input: GatewayInput
        switch frame {
        case .text(let text):
            input = GatewayInput.parse(text: text, recordFailure: recordFailure)
        case .binary(let data):
            input = GatewayInput.parseBinary(data, recordFailure: recordFailure)
        }
        await handleInput(input, phone: phone, session: session)
    }

    private func handleInput(
        _ input: GatewayInput,
        phone: EnrolledPhone,
        session: any GatewayWebSocketSession
    ) async {
        let send: @Sendable (GatewayFrame) async throws -> Void = { frame in
            try await session.send(frame)
        }
        switch input {
        case .ignored, .invalid:
            break
        case .connectionReady(let ref):
            onReadyReport?(.ready(ref))
        case .request(let request):
            await gateway.start(request, phone: phone, confirm: session.confirmFrames, send: send)
        case .awaitsBody(let awaiting):
            await gateway.holdUntilBody(awaiting, send: send)
        case .body(let body):
            await gateway.startWithBody(body, phone: phone, confirm: session.confirmFrames, send: send)
        case .cancel(let id):
            await gateway.cancel(id: id)
        case .credit(let id, let bytes):
            await gateway.grantCredit(id: id, bytes: bytes)
        case .usageLimit(let limit):
            await gateway.startUsageLimitReport(limit)
        case .route(let route, let reportsReady):
            setRoute(route)
            if !reportsReady { onReadyReport?(.unsupported) }
        case .owner(let owner):
            guard case .asleep(let host, _) = state else { return }
            isLinked = owner.isLinked
            let change: LinkedAccount.Change
            switch phone {
            case .known(let id): change = .owner(id, owner)
            case .unreadable: change = .refresh
            }
            setState(.asleep(host: host, isLinked: isLinked), accountChange: change)
        }
    }

    func awaitBackoffOrSignal(milliseconds: Int64) async -> Bool {
        if Task.isCancelled {
            return false
        }
        if pendingSignalWhileWaiting {
            pendingSignalWhileWaiting = false
            return true
        }
        nextSleepId &+= 1
        let sleepId = nextSleepId
        return await withTaskCancellationHandler {
            await withCheckedContinuation { continuation in
                if Task.isCancelled {
                    continuation.resume(returning: false)
                    return
                }
                if pendingSignalWhileWaiting {
                    pendingSignalWhileWaiting = false
                    continuation.resume(returning: true)
                    return
                }
                activeSleepId = sleepId
                signalWakeContinuation = continuation
                sleepTask = Task { [sleeper] in
                    do {
                        try await sleeper.sleep(milliseconds: milliseconds)
                        self.finishBackoffSleep(wokeBySignal: false, id: sleepId)
                    } catch is CancellationError {
                    } catch {
                        self.finishBackoffSleep(wokeBySignal: false, id: sleepId)
                    }
                }
            }
        } onCancel: {
            Task {
                await self.finishBackoffSleep(wokeBySignal: false, id: sleepId)
            }
        }
    }

    func finishBackoffSleep(wokeBySignal: Bool, id: UInt64? = nil) {
        if let id, activeSleepId != id {
            return
        }
        activeSleepId = nil
        sleepTask?.cancel()
        sleepTask = nil
        if let continuation = signalWakeContinuation {
            signalWakeContinuation = nil
            continuation.resume(returning: wokeBySignal)
        }
    }
}
