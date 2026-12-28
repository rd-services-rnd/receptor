import ReceptorCore

enum ActivityItemText {
    static let missing = "Moved or deleted. Receptor can’t find it."
    static let unreadable = "Receptor couldn’t open it. Try again."
    static let downloading = "Downloading from iCloud"
    static let linkBroken = "Stopped working. The file changed or moved."
    static let linkOffline = "Receptor isn’t connected right now. Try again in a moment."
    static let linkNotEnded = "Receptor couldn’t end the link. Try again."
    private static let photo = "Photo"

    static func buildSectionTitle(_ item: ActivityItem) -> String {
        if case .file(let path, _) = item, ActivityFileFacts.isPicture(path: path) {
            return photo
        }
        return item.sectionTitle
    }

    static func buildAccessOff(_ ability: IosAbility) -> String {
        "\(ability.label) is off for Receptor."
    }

    static func buildNotChosen(_ ability: IosAbility) -> String {
        "You haven’t shared this one with Receptor. \(ability.label) is set to selected items only."
    }
}
