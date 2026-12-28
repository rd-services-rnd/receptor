import SwiftUI
import UIKit

enum RootLayout: Equatable {
    case tabs
    case sidebar

    static func find(idiom: UIUserInterfaceIdiom, sizeClass: UserInterfaceSizeClass?) -> RootLayout {
        idiom == .pad && sizeClass == .regular ? .sidebar : .tabs
    }
}

extension EnvironmentValues {
    @Entry var rootLayout: RootLayout = .tabs
}
