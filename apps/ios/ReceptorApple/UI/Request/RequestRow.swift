import Foundation
import ReceptorCore

enum RequestRow: Equatable {
    case fact(label: String, value: String)
    case note(String)
    case keepOpen
    case picture(Data)
    case said(String)
    case command(String)

    static func list(_ request: CommandAsk, modeLabel: String?) -> [RequestRow] {
        var rows = request.subject.map(listSubject) ?? []
        if let reason = request.reason {
            rows.append(.said("\(request.agentName) says: “\(reason)”"))
        }
        rows.append(.command(request.commandLine))
        if !request.abilities.isEmpty {
            rows.append(.fact(label: "Uses", value: NameList.build(request.abilities.map(\.label))))
        }
        if let modeLabel {
            rows.append(.fact(label: "Mode", value: modeLabel))
        }
        return rows
    }

    static func list(_ step: AskedAct) -> [RequestRow] {
        guard let subject = step.subject else {
            return step.change == nil ? [.command(step.line)] : []
        }
        return listSubject(subject)
    }

    private static func listSubject(_ subject: AskSubject) -> [RequestRow] {
        switch subject {
        case .view(let place): listPlace(place)
        case .send(let send): listPlace(send.place) + listSend(send)
        case .save(let media): listMedia(media)
        case .photo: []
        case .message(let text): [.fact(label: "Message", value: text)]
        }
    }

    private static func listPlace(_ place: FilePlace) -> [RequestRow] {
        [.fact(label: "File", value: place.name), .fact(label: "Folder", value: place.folder)]
    }

    private static func listMedia(_ media: AskedMedia) -> [RequestRow] {
        [.picture(media.picture), .fact(label: "File", value: media.name), buildSize(media.sizeBytes)]
    }

    private static func buildSize(_ sizeBytes: Int64) -> RequestRow {
        .fact(label: "Size", value: sizeBytes.formatted(.byteCount(style: .file)))
    }

    private static func listSend(_ send: AskedSend) -> [RequestRow] {
        var rows: [RequestRow] = [
            .fact(label: "Type", value: send.kind),
            buildSize(send.sizeBytes),
            .fact(label: "Link works for", value: send.link.worksFor),
        ]
        if let note = send.link.accessNote {
            rows.append(.note(note))
        }
        if send.needsReceptorOpen {
            rows.append(.keepOpen)
        }
        return rows
    }
}
