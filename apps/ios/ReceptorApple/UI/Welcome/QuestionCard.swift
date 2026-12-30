import ReceptorCore
import SwiftUI

struct QuestionCard: View {
    let question: SetupQuestion

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            QuestionDrawing(scene: question.scene)
            Text(question.text)
                .font(ReceptorType.title)
                .foregroundStyle(ReceptorPalette.text)
                .fixedSize(horizontal: false, vertical: true)
                .padding(Dimens.inset)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .background(ReceptorPalette.surface)
        .clipShape(RoundedRectangle(cornerRadius: Dimens.groupRadius))
        .accessibilityElement(children: .combine)
    }
}
