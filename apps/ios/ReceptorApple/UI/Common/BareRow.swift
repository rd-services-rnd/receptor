import SwiftUI

extension View {
    func bareRow(isAfterBareRow: Bool = false) -> some View {
        padding(.horizontal, Dimens.unit)
            .padding(.top, isAfterBareRow ? 0 : Dimens.inset)
            .padding(.bottom, Dimens.inset)
            .frame(maxWidth: .infinity, alignment: .leading)
            .listRowBackground(Color.clear)
            .listRowInsets(EdgeInsets())
    }
}
