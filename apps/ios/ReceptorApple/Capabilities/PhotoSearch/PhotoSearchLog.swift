import os

enum PhotoSearchLogEvent: String, Sendable {
    case settingsReadFailed, settingsNewer, settingsInvalid, settingsSaveFailed, settingsMoveFailed
    case indexDeletePending, indexOpenLocked, indexCorruptOrUnknownVersion, indexSizeFailed, indexFailed, indexProgress
    case sheetEncodeFailed, textPatternFailed
    case historyUnavailable, tokenUnavailable, analysisFailed, imageUnavailable, registrationFailed, scheduleFailed
}

enum PhotoSearchLog {
    private static let logger = Logger(subsystem: StorageNames.logSubsystem, category: StorageNames.logCategory)

    static func record(_ event: PhotoSearchLogEvent) {
        logger.error("\(event.rawValue, privacy: .public)")
    }

    static func record(_ event: PhotoSearchLogEvent, code: Int) {
        logger.error("\(event.rawValue, privacy: .public) code \(code, privacy: .public)")
    }

    static func recordCounts(_ event: PhotoSearchLogEvent, processed: Int, remaining: Int) {
        logger.info("\(event.rawValue, privacy: .public) processed \(processed, privacy: .public) remaining \(remaining, privacy: .public)")
    }
}
