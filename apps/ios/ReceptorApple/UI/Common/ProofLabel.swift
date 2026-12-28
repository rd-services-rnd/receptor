import SwiftUI

struct ProofLabel: View {
    let verb: String
    let biometry: Biometry?
    @Environment(\.dynamicTypeSize) private var textSize

    var body: some View {
        if let biometry, !textSize.isAccessibilitySize {
            Label("\(verb) with \(biometry.name)", systemImage: biometry.symbolName)
        } else {
            Text(biometry.map { "\(verb) with \($0.name)" } ?? verb)
        }
    }
}
