import SwiftUI

struct NoticesHint: View {
    @Environment(OwnerProblems.self) private var problems

    var body: some View {
        if let line = Self.findLine(permission: problems.noticePermission) {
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
    }

    static func findLine(permission: NoticePermission?) -> String? {
        permission == .refused ? "Check Receptor for requests." : nil
    }
}
