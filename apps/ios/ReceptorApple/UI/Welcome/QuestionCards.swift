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
            pictures
        }
    }

    private var pictures: some View {
        HStack(spacing: Dimens.itemGap) {
            ForEach(questions) { question in
                Button { show(question) } label: {
                    QuestionDrawing(scene: question.scene)
                        .frame(width: Dimens.questionPicture)
                        .clipShape(RoundedRectangle(cornerRadius: Dimens.codeRadius))
                        .padding(Dimens.unit)
                        .overlay {
                            RoundedRectangle(cornerRadius: Dimens.codeRadius + Dimens.unit)
                                .strokeBorder(question.id == shownId ? ReceptorPalette.text : .clear, lineWidth: Dimens.pictureEdge)
                        }
                }
                .buttonStyle(.plain)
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
        .accessibilityIdentifier(ScreenIds.welcomePictures)
    }

    private func show(places: Int) {
        guard let next = SetupQuestion.find(places: places, from: shownId, in: questions) else {
            return
        }
        show(next)
    }

    private func show(_ question: SetupQuestion) {
        withAnimation { shownId = question.id }
    }
}
