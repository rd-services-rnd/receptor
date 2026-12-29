import ReceptorCore
import SwiftUI

struct QuestionCards: View {
    static let widthShare: CGFloat = 0.85
    let questions: [SetupQuestion]
    @Binding var shownId: SetupQuestion.ID?

    var body: some View {
        VStack(spacing: Dimens.itemGap) {
            ScrollView(.horizontal) {
                HStack(spacing: Dimens.itemGap) {
                    ForEach(questions) { question in
                        QuestionCard(question: question)
                            .containerRelativeFrame(.horizontal) { widthPt, _ in widthPt * Self.widthShare }
                    }
                }
                .fixedSize(horizontal: false, vertical: true)
                .scrollTargetLayout()
            }
            .scrollTargetBehavior(.viewAligned)
            .scrollPosition(id: $shownId, anchor: .center)
            .scrollIndicators(.hidden)
            .scrollClipDisabled()
            dots
        }
    }

    private var dots: some View {
        HStack(spacing: Dimens.labelGap) {
            ForEach(questions) { question in
                Circle()
                    .fill(question.id == shownId ? ReceptorPalette.text : ReceptorPalette.chevron)
                    .frame(width: Dimens.pageDot, height: Dimens.pageDot)
            }
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Question")
        .accessibilityValue(SetupQuestion.find(id: shownId)?.text ?? "")
        .accessibilityAdjustableAction { direction in
            switch direction {
            case .increment: show(places: 1)
            case .decrement: show(places: -1)
            @unknown default: break
            }
        }
        .accessibilityIdentifier(ScreenIds.welcomeDots)
    }

    private func show(places: Int) {
        guard let next = SetupQuestion.find(places: places, from: shownId, in: questions) else {
            return
        }
        withAnimation { shownId = next.id }
    }
}
