import Foundation

public struct CommandOption: Sendable, Equatable {
    public let name: String
    public let value: String?
    public let help: String

    public init(name: String, value: String?, help: String) {
        self.name = name
        self.value = value
        self.help = help
    }
}

public struct ParsedArgs: Sendable, Equatable {
    public let positionals: [String]
    private let values: [String: [String]]
    private let flags: Set<String>
    private let tokens: [Token]

    private struct Token: Sendable, Equatable {
        let option: String?
        let words: [String]
    }

    private init(positionals: [String], values: [String: [String]], flags: Set<String>, tokens: [Token]) {
        self.positionals = positionals
        self.values = values
        self.flags = flags
        self.tokens = tokens
    }

    public func listWords(without options: Set<String>) -> [String] {
        tokens.filter { token in token.option.map { !options.contains($0) } ?? true }.flatMap(\.words)
    }

    public func hasFlag(_ name: String) -> Bool {
        flags.contains(name)
    }

    public func findOpt(_ name: String) -> String? {
        values[name]?.last
    }

    public func listAll(_ name: String) -> [String] {
        values[name] ?? []
    }

    public func findInt(_ name: String) throws -> Int? {
        guard let raw = findOpt(name) else {
            return nil
        }
        guard let parsed = Int32(raw) else {
            throw UsageError("--\(name) needs a whole number, got '\(raw)'")
        }
        return Int(parsed)
    }

    public func getPositional(at index: Int, label: String) throws -> String {
        guard index >= 0 && index < positionals.count else {
            throw UsageError("missing \(label)")
        }
        return positionals[index]
    }

    public static func parse(argv: [String], options: [CommandOption]) throws -> ParsedArgs {
        let byName = Dictionary(options.map { ($0.name, $0) }, uniquingKeysWith: { _, latest in latest })
        var positionals: [String] = []
        var values: [String: [String]] = [:]
        var flags: Set<String> = []
        var tokens: [Token] = []
        var i = 0
        var onlyPositionals = false
        while i < argv.count {
            let start = i
            var option: String?
            let arg = argv[i]
            if onlyPositionals || !arg.hasPrefix("-") || arg == "-" {
                positionals.append(arg)
            } else if arg == "--" {
                onlyPositionals = true
            } else if arg == "-h" {
                flags.insert("help")
            } else if arg.hasPrefix("--") {
                let body = String(arg.dropFirst(2))
                let (key, inline): (String, String?)
                if let equalsIndex = body.firstIndex(of: "=") {
                    key = String(body[..<equalsIndex])
                    inline = String(body[body.index(after: equalsIndex)...])
                } else {
                    key = body
                    inline = nil
                }
                option = key
                guard let opt = byName[key] else {
                    throw UsageError("unknown option --\(key)")
                }
                if opt.value == nil {
                    if inline != nil {
                        throw UsageError("--\(key) takes no value")
                    }
                    flags.insert(key)
                } else {
                    let value: String
                    if let inline {
                        value = inline
                    } else {
                        i += 1
                        guard i < argv.count else {
                            throw UsageError("--\(key) needs a value (\(opt.value!))")
                        }
                        value = argv[i]
                    }
                    values[key, default: []].append(value)
                }
            } else {
                throw UsageError("unknown option \(arg) (use --long-form options)")
            }
            i += 1
            tokens.append(Token(option: option, words: Array(argv[start..<i])))
        }
        return ParsedArgs(positionals: positionals, values: values, flags: flags, tokens: tokens)
    }
}
