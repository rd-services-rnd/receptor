import Foundation

@MainActor
final class PushTokenDelivery {
    private let registrar: PushTokenRegistrar
    private var pending: Task<Void, Never>?
    private var isDeleting = false
    private(set) var registeredToken: Data?

    init(registrar: PushTokenRegistrar) {
        self.registrar = registrar
    }

    func send(_ token: Data, onlyIfNeeded: Bool = false) async {
        guard !isDeleting else { return }
        let previous = pending
        let delivery = Task {
            await previous?.value
            guard !isDeleting, !onlyIfNeeded || registeredToken != token else { return }
            registeredToken = nil
            if await registrar.send(deviceToken: token) == .registered {
                registeredToken = token
            }
        }
        pending = delivery
        await delivery.value
    }

    func delete() async {
        isDeleting = true
        await pending?.value
        registeredToken = nil
        _ = await registrar.delete()
    }

    func restore(_ token: Data?) async {
        isDeleting = false
        if let token { await send(token) }
    }
}
