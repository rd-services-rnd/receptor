import SwiftUI

struct NoticesHint: View {
    @Environment(OwnerProblems.self) private var problems
    @Environment(\.dynamicTypeSize) private var textSize
    var isMatchingNext = false

    var body: some View {
        if let line = Self.findLine(
            permission: problems.noticePermission,
            isMatchingNext: isMatchingNext,
            isLargeText: textSize.isAccessibilitySize
        ) {
            Section {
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
                .bareRow()
            }
        }
    }

    static func findLine(permission: NoticePermission?, isMatchingNext: Bool, isLargeText: Bool) -> String? {
        switch permission {
        case .notAsked where isLargeText: "Receptor can alert you to sign-ins and requests."
        case .notAsked: "Receptor can notify you when it’s time to match a number or review a request."
        case .refused where isMatchingNext: "When a number appears, come back to Receptor."
        case .refused, .allowed, nil: nil
        }
    }
}
