import SwiftUI

struct ProofErrorRow: View {
    let message: String

    var body: some View {
        Label(message, systemImage: "exclamationmark.triangle")
            .foregroundStyle(ReceptorPalette.danger)
    }
}

struct ProofErrorAboveAction: View {
    let message: String?
    let identifier: String

    var body: some View {
        if let message {
            ProofErrorRow(message: message)
                .font(ReceptorType.body)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityIdentifier(identifier)
        }
    }
}
