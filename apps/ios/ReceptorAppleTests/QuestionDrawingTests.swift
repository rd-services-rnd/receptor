import ReceptorCore
import SwiftUI
import Testing
@testable import Receptor

@MainActor
struct QuestionDrawingTests {
    @Test func everyQuestionHasItsOwnDrawingInLightAndDark() throws {
        let drawings = try SetupQuestion.all.flatMap { question in
            try [ColorScheme.light, .dark].map { try render(question.scene, in: $0) }
        }

        #expect(Set(drawings).count == SetupQuestion.all.count * 2)
    }

    private func render(_ scene: SetupQuestion.Scene, in colours: ColorScheme) throws -> Data {
        let drawing = QuestionDrawing(scene: scene)
            .frame(width: ScenePen.sizePt.width, height: ScenePen.sizePt.height)
            .environment(\.colorScheme, colours)
        return try #require(ImageRenderer(content: drawing).uiImage?.pngData())
    }
}
