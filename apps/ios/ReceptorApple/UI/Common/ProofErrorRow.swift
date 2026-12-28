import SwiftUI

struct ProofErrorRow: View {
    let message: String

    var body: some View {
        Label(message, systemImage: "exclamationmark.triangle")
            .foregroundStyle(ReceptorPalette.danger)
    }
}
