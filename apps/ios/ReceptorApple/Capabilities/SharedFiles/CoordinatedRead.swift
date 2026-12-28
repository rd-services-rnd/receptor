import Foundation
import ReceptorCore

enum CoordinatedRead {
    static let waitSeconds = 10

    static func run<Answer>(_ location: AppFileLocation, body: (URL) throws -> Answer) throws -> Answer {
        nonisolated(unsafe) let coordinator = NSFileCoordinator(filePresenter: nil)
        let timeout = DispatchWorkItem { coordinator.cancel() }
        DispatchQueue.global().asyncAfter(deadline: .now() + .seconds(waitSeconds), execute: timeout)
        defer { timeout.cancel() }
        var coordinationError: NSError?
        var answer: Result<Answer, any Error>?
        coordinator.coordinate(readingItemAt: location.url, options: .withoutChanges, error: &coordinationError) { url in
            timeout.cancel()
            answer = Result { try body(url) }
        }
        guard let answer else {
            AppLog.record(.sharedReadNotStarted)
            throw FileReachText.buildSlow(location.agentPath)
        }
        return try answer.get()
    }
}
