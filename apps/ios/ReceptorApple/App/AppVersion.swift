import Foundation

enum AppVersion {
    static let unknown = "0"
    static let shortVersionKey = "CFBundleShortVersionString"

    static func find() -> String {
        Bundle.main.object(forInfoDictionaryKey: shortVersionKey) as? String ?? unknown
    }
}
