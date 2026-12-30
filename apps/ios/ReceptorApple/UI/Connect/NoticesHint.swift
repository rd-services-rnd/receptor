import SwiftUI

enum NoticesMoment: Equatable {
    case matching
    case asking(String)
}

struct NoticesHint: View {
    @Environment(OwnerProblems.self) private var problems
    @Environment(\.dynamicTypeSize) private var textSize
    let moment: NoticesMoment
    var isOwnSection = true

    var body: some View {
        if let line = Self.findLine(
            permission: problems.noticePermission,
            moment: moment,
            isLargeText: textSize.isAccessibilitySize
        ) {
            if isOwnSection {
                Section { build(line).bareRow() }
            } else {
                build(line)
            }
        }
    }

    private func build(_ line: String) -> some View {
        MarkBeside(alignment: .firstTextBaseline) {
            Image(systemName: "bell")
                .accessibilityHidden(true)
        } content: {
            Text(line)
        }
        .font(ReceptorType.second)
        .foregroundStyle(ReceptorPalette.text2)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier(ScreenIds.noticesHint)
    }

    static func findLine(permission: NoticePermission?, moment: NoticesMoment, isLargeText: Bool) -> String? {
        switch (permission, moment) {
        case (.notAsked, .asking(let name)): "Get alerts when \(name) asks for access."
        case (.notAsked, .matching) where isLargeText: "Receptor can alert you to sign-ins and requests."
        case (.notAsked, .matching): "Receptor can notify you when it’s time to match a number or review a request."
        case (.refused, .matching): "When a number appears, come back to Receptor."
        case (.refused, .asking): "Open Receptor to check for requests."
        case (.allowed, _), (nil, _): nil
        }
    }
}
