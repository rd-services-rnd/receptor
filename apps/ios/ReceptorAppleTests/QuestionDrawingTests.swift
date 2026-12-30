import ReceptorCore
import SwiftUI
import Testing
@testable import Receptor

@MainActor
struct QuestionDrawingTests {
    @Test func everyQuestionHasItsOwnDrawingInLightAndDark() throws {
        let drawings = try SetupQuestion.all.flatMap { question in
            try [ColorScheme.light, .dark].map { try render(QuestionDrawing(scene: question.scene), in: $0) }
        }

        #expect(Set(drawings).count == SetupQuestion.all.count * 2)
    }

    @Test func oneConnectedPhoneAndSeveralHaveTheirOwnDrawings() throws {
        let drawings = try [1, 2].flatMap { count in
            try [ColorScheme.light, .dark].map { try render(PhonesDrawing(count: count), in: $0) }
        }

        #expect(Set(drawings).count == 4)
    }

    @Test func theNotificationHasItsOwnDrawingInLightAndDark() throws {
        let drawings = try [ColorScheme.light, .dark].map { try render(SceneDrawing(draw: AlertScene.draw), in: $0) }

        #expect(Set(drawings).count == 2)
    }

    private func render(_ drawing: some View, in colours: ColorScheme) throws -> Data {
        let drawing = drawing
            .frame(width: ScenePen.sizePt.width, height: ScenePen.sizePt.height)
            .environment(\.colorScheme, colours)
        return try #require(ImageRenderer(content: drawing).uiImage?.pngData())
    }
}
