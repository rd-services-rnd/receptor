import Foundation

public enum ReplaceableAgents {
    public enum KnownClient: CaseIterable, Sendable {
        case claude
        case chatGpt
        case claudeCode
        case other

        var registeredNames: [String] {
            switch self {
            case .claude: ["Claude"]
            case .chatGpt: ["ChatGPT", "OpenAI"]
            case .claudeCode: ["Claude Code"]
            case .other: []
            }
        }

        public static func fromClientName(_ clientName: String) -> KnownClient {
            let words = toWords(clientName)
            var bestClient: KnownClient = .other
            var bestWordCount = 0
            for client in allCases {
                for registeredName in client.registeredNames {
                    let targetWords = toWords(registeredName)
                    if !targetWords.isEmpty,
                       containsSlice(words, targetWords),
                       targetWords.count > bestWordCount {
                        bestClient = client
                        bestWordCount = targetWords.count
                    }
                }
            }
            return bestClient
        }

        private static func toWords(_ name: String) -> [String] {
            var words: [String] = []
            var current = ""
            for scalar in name.lowercased().unicodeScalars {
                if scalar.properties.generalCategory.isLetterOrNumber {
                    current.unicodeScalars.append(scalar)
                } else if !current.isEmpty {
                    words.append(current)
                    current = ""
                }
            }
            if !current.isEmpty {
                words.append(current)
            }
            return words
        }

        private static func containsSlice(_ words: [String], _ target: [String]) -> Bool {
            guard words.count >= target.count else {
                return false
            }
            for start in 0...(words.count - target.count) {
                if Array(words[start..<(start + target.count)]) == target {
                    return true
                }
            }
            return false
        }
    }

    public static func list(
        clientName: String,
        connections: [Connection],
        isSignedIn: (String) -> Bool
    ) -> [Connection] {
        connections
            .filter { isReplaceable(clientName: clientName, connection: $0, isSignedIn: isSignedIn) }
            .sorted { lhs, rhs in
                let lhsSignIn = toLastSignInMs(lhs)
                let rhsSignIn = toLastSignInMs(rhs)
                if lhsSignIn != rhsSignIn {
                    return lhsSignIn > rhsSignIn
                }
                return lhs.lastUsedAt > rhs.lastUsedAt
            }
    }

    public static func isReplaceable(
        clientName: String,
        connection: Connection,
        isSignedIn: (String) -> Bool
    ) -> Bool {
        isSameApp(clientName, connection.clientName) && !isSignedIn(connection.id)
    }

    public static func toLastSignInMs(_ connection: Connection) -> Int64 {
        connection.signedInAt ?? connection.createdAt
    }

    static func isSameApp(_ clientName: String, _ otherClientName: String) -> Bool {
        let client = KnownClient.fromClientName(clientName)
        if client == .other {
            return clientName.compare(otherClientName, options: .caseInsensitive) == .orderedSame
        }
        return KnownClient.fromClientName(otherClientName) == client
    }
}

private extension Unicode.GeneralCategory {
    var isLetterOrNumber: Bool {
        switch self {
        case .uppercaseLetter, .lowercaseLetter, .titlecaseLetter, .modifierLetter, .otherLetter,
             .decimalNumber, .letterNumber, .otherNumber:
            true
        default:
            false
        }
    }
}
