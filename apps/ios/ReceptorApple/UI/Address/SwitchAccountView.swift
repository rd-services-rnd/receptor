import SwiftUI

struct LinkedAccountSection: View {
    @Environment(AddressModel.self) private var address

    var body: some View {
        if let account = address.account {
            Section {
                Text(verbatim: account.value)
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier(ScreenIds.addressAccount)
            } header: {
                SectionTitle(title: "Linked account")
            }
        }
    }
}

struct SwitchAccountView: View {
    @Environment(AddressModel.self) private var address
    @Environment(\.dismiss) private var dismiss
    let code: AddressLinkCode

    var body: some View {
        List {
            LinkedAccountSection()
            Section {
                Text(AddressText.transferWarning)
                    .bareRow()
                code
            }
            Section {
                Button("Cancel", role: .cancel) { dismiss() }
            }
        }
        .receptorList(startsWith: address.account == nil ? .bareRow : .card)
        .navigationTitle(AddressText.linkOtherAccount)
        .toolbarTitleDisplayMode(.inline)
    }
}
