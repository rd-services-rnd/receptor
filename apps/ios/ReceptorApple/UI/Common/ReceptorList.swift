import SwiftUI

extension View {
    func receptorList(startsWith start: ListStart = .card) -> some View {
        listStyle(.insetGrouped)
            .scrollContentBackground(.hidden)
            .background(ReceptorPalette.bg)
            .listSectionSpacing(.compact)
            .contentMargins(.top, start.topMarginPt, for: .scrollContent)
            .environment(\.defaultMinListRowHeight, Dimens.row)
            .readableMargins()
    }

    func receptorSelectableList(startsWith start: ListStart = .card) -> some View {
        receptorList(startsWith: start).tint(ReceptorPalette.tonal)
    }
}
