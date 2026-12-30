import ReceptorCore

struct UseNotice: Equatable, OwnerNotice {
    static let failure = AppLogEvent.useNoticeNotPosted
    static let threadId = "use"
    static let id = "use"
    static let shownMs: Int64 = 10_000

    let title: String
    let body: String

    var id: String { Self.id }
    var threadId: String { Self.threadId }
    var isSilent: Bool { true }

    static func build(agentName: String?, ability: IosAbility?, deviceName: String) -> UseNotice {
        let text = WakeCardText.build(.using(agentName: agentName, ability: ability), isStale: false, deviceName: deviceName)
        return UseNotice(title: text.title, body: text.ability?.label ?? "")
    }
}

@MainActor
final class UseNotices {
    private let post: @MainActor (UseNotice) async -> Void
    private let remove: @MainActor () -> Void
    private let hold: BackgroundGrace

    init(
        post: @escaping @MainActor (UseNotice) async -> Void,
        remove: @escaping @MainActor () -> Void,
        hold: BackgroundGrace = BackgroundGrace(budgetMs: UseNotice.shownMs)
    ) {
        self.post = post
        self.remove = remove
        self.hold = hold
    }

    func show(_ notice: UseNotice) async {
        hold.begin { [remove] in remove() }
        await post(notice)
    }
}
