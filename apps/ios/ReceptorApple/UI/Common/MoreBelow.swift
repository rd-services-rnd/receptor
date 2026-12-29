import SwiftUI

struct MoreBelow: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var isMotionReduced
    let background: Color
    let isShown: Bool
    @State private var reach = ScrollReach.none
    @State private var position = ScrollPosition()

    func body(content: Content) -> some View {
        content
            .scrollPosition($position)
            .onScrollGeometryChange(for: ScrollReach.self, of: ScrollReach.build) { _, reach in
                self.reach = reach
            }
            .overlay(alignment: .bottom) {
                if isShown && reach.hasMore {
                    cue
                }
            }
    }

    private var cue: some View {
        VStack(spacing: 0) {
            LinearGradient(colors: [background.opacity(0), background], startPoint: .top, endPoint: .bottom)
                .frame(height: Dimens.fade)
                .allowsHitTesting(false)
                .accessibilityHidden(true)
            Button("Scroll down", systemImage: "arrow.down", action: scrollOn)
                .labelStyle(.iconOnly)
                .buttonStyle(RoundButtonStyle())
                .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
                .padding(.bottom, Dimens.labelGap)
                .frame(maxWidth: .infinity)
                .background(background)
                .accessibilityIdentifier(ScreenIds.moreBelow)
            BottomEdgeCover(background: background)
        }
    }

    private func scrollOn() {
        withAnimation(isMotionReduced ? nil : .default) {
            position.scrollTo(y: reach.nextTopPt)
        }
    }
}

extension View {
    func moreBelow(background: Color = ReceptorPalette.bg, isShown: Bool = true) -> some View {
        modifier(MoreBelow(background: background, isShown: isShown))
    }
}
