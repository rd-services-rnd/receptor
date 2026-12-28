import SwiftUI

extension View {
    func screenId(_ id: String) -> some View {
        accessibilityElement(children: .contain)
            .accessibilityIdentifier(id)
    }
}
