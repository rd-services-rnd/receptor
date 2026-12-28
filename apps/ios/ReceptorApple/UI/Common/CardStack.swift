import SwiftUI

struct CardStack<Cards: View>: View {
    @ViewBuilder let cards: Cards

    var body: some View {
        Group(subviews: cards) { shown in
            if !shown.isEmpty {
                Section {
                    VStack(spacing: Dimens.stackGap) { shown }
                        .bareRow(isAfterBareRow: true)
                }
            }
        }
    }
}
