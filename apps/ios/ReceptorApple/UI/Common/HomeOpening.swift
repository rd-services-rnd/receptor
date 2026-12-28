import SwiftUI

extension View {
    func onHomeOpening(perform action: @escaping () -> Void) -> some View {
        modifier(HomeOpening(action: action))
    }

    func scrollsUpOnHomeOpening(to topId: String) -> some View {
        ScrollViewReader { scroll in
            onHomeOpening { scroll.scrollTo(topId, anchor: .stoppedByTopEdge) }
        }
    }
}

private extension UnitPoint {
    static let stoppedByTopEdge = UnitPoint.center
}

private struct HomeOpening: ViewModifier {
    @Environment(OwnerProblems.self) private var problems
    let action: () -> Void

    func body(content: Content) -> some View {
        content.onChange(of: problems.homeOpenings) { action() }
    }
}
