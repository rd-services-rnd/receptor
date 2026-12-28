import SwiftUI

enum AnswerGuard {
    static let delayMs = 800
    static let finalSeconds = 20
    static let waitingOpacity: Double = 0.4

    static func waitForArming() async -> Bool {
        do {
            try await Task.sleep(for: .milliseconds(delayMs))
            return true
        } catch {
            return false
        }
    }
}

struct ArmingFill: View {
    let isArmed: Bool
    @Environment(\.accessibilityReduceMotion) private var isMotionReduced
    @State private var fraction: CGFloat = 0

    var body: some View {
        GeometryReader { proxy in
            CapsuleButtonStyle.shape
                .fill(ReceptorPalette.onInk.opacity(AnswerGuard.waitingOpacity))
                .frame(width: proxy.size.width * fraction)
        }
        .opacity(isArmed || isMotionReduced ? 0 : 1)
        .allowsHitTesting(false)
        .onAppear {
            guard !isMotionReduced else {
                return
            }
            withAnimation(.linear(duration: Double(AnswerGuard.delayMs) / TimeText.millisecondsPerSecond)) {
                fraction = 1
            }
        }
    }
}
