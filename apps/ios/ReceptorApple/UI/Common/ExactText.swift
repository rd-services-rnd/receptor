import SwiftUI

extension View {
    func wrapsWithoutHyphens() -> some View {
        typesettingLanguage(Locale.Language(identifier: "zxx"))
            .fixedSize(horizontal: false, vertical: true)
    }
}
