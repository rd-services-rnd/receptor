import SwiftUI

struct AddressDisclosure: View {
    var body: some View {
        DisclosureGroup("Privacy") {
            Text(AddressText.disclosure)
                .font(ReceptorType.second)
                .fixedSize(horizontal: false, vertical: true)
        }
        .foregroundStyle(ReceptorPalette.text)
        .disclosureGroupStyle(.openingRow)
    }
}
