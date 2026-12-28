import SwiftUI

extension Binding where Value == Bool {
    static func member<Element: Hashable>(_ element: Element, of set: Binding<Set<Element>>) -> Binding<Bool> {
        Binding(
            get: { set.wrappedValue.contains(element) },
            set: { isOn in
                if isOn {
                    set.wrappedValue.insert(element)
                } else {
                    set.wrappedValue.remove(element)
                }
            }
        )
    }
}
