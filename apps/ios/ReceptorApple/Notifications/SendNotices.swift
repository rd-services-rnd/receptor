import ReceptorCore

@MainActor
final class SendNotices {
    private let activity: AppActivity
    private let post: @MainActor (FileNotice) async -> Void
    private var askedLinkIds: Set<String> = []

    init(activity: AppActivity = AppActivity(), post: @escaping @MainActor (FileNotice) async -> Void) {
        self.activity = activity
        self.post = post
    }

    func askToKeepOpen(_ link: FileLink) async {
        guard await !activity.waitUntilActive(), askedLinkIds.insert(link.id).inserted else {
            return
        }
        await post(FileNotice.build(sending: link))
    }
}
