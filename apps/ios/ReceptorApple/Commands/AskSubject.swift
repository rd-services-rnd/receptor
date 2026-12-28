import Foundation
import ReceptorCore

enum AskSubject: Sendable, Equatable {
    case view(FilePlace)
    case send(AskedSend)
    case save(AskedMedia)
    case photo(CameraLens)
    case message(String)

    func toVisible() -> AskSubject {
        switch self {
        case .view(let place): .view(place.toVisible())
        case .send(let send): .send(send.toVisible())
        case .save(let media): .save(media.toVisible())
        case .photo: self
        case .message(let text): .message(RequestText.toVisibleLine(text))
        }
    }
}

struct AskedMedia: Sendable, Equatable {
    let name: String
    let sizeBytes: Int64
    let picture: Data

    func toVisible() -> AskedMedia {
        AskedMedia(name: RequestText.toVisibleLine(name), sizeBytes: sizeBytes, picture: picture)
    }
}

struct AskedAct: Sendable, Equatable {
    let number: Int
    let command: IosCommand
    let line: String
    let subject: AskSubject?
    let change: ChangePreview?

    var asked: AskedCommand {
        AskedCommand(command: command, change: change)
    }

    var title: String {
        CommandText.buildTitle(asked)
    }

    func toVisible() -> AskedAct {
        AskedAct(number: number, command: command, line: RequestText.toVisible(line), subject: subject?.toVisible(), change: change)
    }
}

struct AskedSend: Sendable, Equatable {
    let place: FilePlace
    let kind: String
    let sizeBytes: Int64
    let needsReceptorOpen: Bool
    let link: FileLinkTerms

    func toVisible() -> AskedSend {
        AskedSend(
            place: place.toVisible(),
            kind: RequestText.toVisibleLine(kind),
            sizeBytes: sizeBytes,
            needsReceptorOpen: needsReceptorOpen,
            link: link
        )
    }
}
