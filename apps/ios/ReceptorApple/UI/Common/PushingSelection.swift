import SwiftUI

enum PushingSelection {
    static func build<Item: Hashable>(onto path: Binding<[Item]>) -> Binding<Item?> {
        Binding<Item?>(
            get: { nil },
            set: { item in
                if let item {
                    path.wrappedValue = [item]
                }
            }
        )
    }
}
