import SwiftUI

enum PushingSelection {
    static func build<Item: Hashable>(onto path: Binding<NavigationPath>) -> Binding<Item?> {
        Binding<Item?>(
            get: { nil },
            set: { item in
                if let item {
                    path.wrappedValue = NavigationPath([item])
                }
            }
        )
    }
}
