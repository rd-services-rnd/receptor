import Foundation

enum NameList {
    static func build(_ names: [String]) -> String {
        ListFormatter.localizedString(byJoining: names)
    }
}
