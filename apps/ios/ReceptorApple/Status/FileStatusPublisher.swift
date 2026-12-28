import Foundation
import ReceptorCore
import WidgetKit

@MainActor
final class FileStatusPublisher: StatusPublishing {
    private let fileUrl: URL
    private var last: StatusSnapshot?

    init(folder: StorageFolder) {
        fileUrl = folder.fileUrl(.status)
    }

    func publish(_ snapshot: StatusSnapshot) {
        guard snapshot.shouldReplace(last) else {
            return
        }
        do {
            try snapshot.build().write(to: fileUrl, options: [.atomic, StorageNames.dataWriteProtection])
        } catch {
            AppLog.record(.statusWriteFailed)
            return
        }
        last = snapshot
        WidgetCenter.shared.reloadAllTimelines()
    }
}
