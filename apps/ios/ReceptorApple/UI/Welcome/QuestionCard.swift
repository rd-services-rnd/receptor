import ReceptorCore
import SwiftUI

struct QuestionCard: View {
    let question: SetupQuestion

    var body: some View {
        VStack(alignment: .leading, spacing: Dimens.itemGap) {
            HStack {
                Image(systemName: question.ability.symbolName)
                    .font(ReceptorType.body)
                    .foregroundStyle(ReceptorPalette.text)
                    .accessibilityHidden(true)
                Spacer()
                Text("Example")
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
            Text(question.text)
                .font(ReceptorType.title)
                .foregroundStyle(ReceptorPalette.text)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: Dimens.itemGap)
            QuestionExample(example: question.example)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(Dimens.inset)
        .frame(maxWidth: .infinity, minHeight: Dimens.questionCard, maxHeight: .infinity, alignment: .topLeading)
        .background(RoundedRectangle(cornerRadius: Dimens.groupRadius).fill(ReceptorPalette.surface))
        .accessibilityElement(children: .combine)
    }
}

private struct QuestionExample: View {
    private static let pictures = ["ExampleCat", "ExampleDog", "ExampleBeach"]
    let example: SetupQuestion.Example

    var body: some View {
        switch example {
        case .pictures:
            HStack(spacing: Dimens.labelGap) {
                ForEach(Self.pictures, id: \.self) { name in
                    Image(decorative: name)
                        .resizable()
                        .aspectRatio(contentMode: .fit)
                        .clipShape(RoundedRectangle(cornerRadius: Dimens.codeRadius))
                }
            }
        case .figure(let value, let detail):
            VStack(alignment: .leading, spacing: Dimens.unit) {
                Text(value)
                    .font(ReceptorType.screenTitle)
                    .foregroundStyle(ReceptorPalette.text)
                Text(detail)
                    .font(ReceptorType.second)
                    .foregroundStyle(ReceptorPalette.text2)
            }
        case .events(let events):
            ExampleEvents(events: events)
        }
    }
}

private struct ExampleEvents: View {
    @Environment(\.dynamicTypeSize) private var textSize
    let events: [SetupQuestion.Event]

    var body: some View {
        Group {
            if textSize.isAccessibilitySize {
                VStack(alignment: .leading, spacing: Dimens.itemGap) {
                    ForEach(events, id: \.day) { event in
                        VStack(alignment: .leading, spacing: 0) { buildCells(event) }
                    }
                }
            } else {
                Grid(alignment: .leadingFirstTextBaseline, horizontalSpacing: Dimens.inset, verticalSpacing: Dimens.labelGap) {
                    ForEach(events, id: \.day) { event in
                        GridRow { buildCells(event) }
                    }
                }
            }
        }
        .font(ReceptorType.body)
    }

    @ViewBuilder
    private func buildCells(_ event: SetupQuestion.Event) -> some View {
        Text(event.day)
            .foregroundStyle(ReceptorPalette.text2)
        Text(event.title)
            .foregroundStyle(ReceptorPalette.text)
    }
}
