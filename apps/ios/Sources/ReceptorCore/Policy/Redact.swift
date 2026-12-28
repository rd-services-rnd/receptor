import Foundation

public enum Redact {
    public static let mark = "[code hidden]"

    private struct CompiledRegex: @unchecked Sendable {
        let regex: NSRegularExpression

        init(_ pattern: String) {
            do {
                self.regex = try NSRegularExpression(pattern: pattern)
            } catch {
                preconditionFailure("Invalid Redact pattern: \(error)")
            }
        }

        func containsMatch(in text: String) -> Bool {
            let range = NSRange(location: 0, length: text.utf16.count)
            return regex.firstMatch(in: text, range: range) != nil
        }

        func replaceMatches(in text: String, with template: String) -> String {
            let range = NSRange(location: 0, length: text.utf16.count)
            return regex.stringByReplacingMatches(in: text, range: range, withTemplate: template)
        }
    }

    private static let hint = CompiledRegex(
        "("
            + "[cC][oO][dD][eE]"
            + "|[oO][tT][pP]"
            + "|[oO][nN][eE][- ][tT][iI][mM][eE]"
            + "|[vV][eE][rR][iI][fF]"
            + "|[pP][aA][sS][sS][cC][oO][dD][eE]"
            + "|[pP][aA][sS][sS] [cC][oO][dD][eE]"
            + "|[sS][eE][cC][uU][rR][iI][tT][yY]"
            + "|2[fF][aA]"
            + "|[tT][wW][oO][- ][fF][aA][cC][tT][oO][rR]"
            + "|[aA][uU][tT][hH][eE][nN][tT][iI][cC][aA][tT]"
            + "|[lL][oO][gG][iI][nN]"
            + "|[lL][oO][gG] [iI][nN]"
            + "|[sS][iI][gG][nN][- ][iI][nN]"
            + "|[pP][iI][nN](?![a-zA-Z0-9_])"
            + "|[kK][oO][dD][eE]"
            + "|[cC]ó[dD][iI][gG][oO]"
            + "|[cC][oO][dD][eE] [dD][eE]"
            + ")"
    )

    private static let code = CompiledRegex(
        "(?<![a-zA-Z0-9_])(?<![0-9][.,/:-])"
            + "(?:[0-9][ \\u00A0\\u202F\\u2011\\u2013-]?){3,7}[0-9]"
            + "(?![a-zA-Z0-9_]|[.,/:-][0-9]|[ \\t\\n\\x0B\\f\\r]?"
            + "(?:%(?=[a-zA-Z0-9_])|(?:[aA][mM]|[pP][mM]|[kK][gG]|[kK][mM]|[mM][iI][nN][sS]?|[hH][oO][uU][rR][sS]?|[dD][aA][yY][sS]?)(?![a-zA-Z0-9_])))"
    )

    private static let alnum = CompiledRegex(
        "(?<![a-zA-Z0-9_-])"
            + "(?=[A-Z0-9-]{6,10}(?![a-zA-Z0-9_-]))"
            + "(?=[^ \\t\\n\\x0B\\f\\r]*[0-9])"
            + "(?=[^ \\t\\n\\x0B\\f\\r]*[A-Z])"
            + "[A-Z0-9]{3,5}-?[A-Z0-9]{3,5}"
            + "(?![a-zA-Z0-9_-])"
    )

    public static func codes(_ text: String?, showsCodes: Bool = false) -> String? {
        guard let text, !showsCodes, hint.containsMatch(in: text) else {
            return text
        }
        return replaceCodes(text)
    }

    public static func hideCodes(_ text: String) -> String {
        hint.containsMatch(in: text) ? replaceCodes(text) : text
    }

    public static func wouldHideCode(_ text: String?, showsCodes: Bool = false) -> Bool {
        codes(text, showsCodes: showsCodes) != text
    }

    private static func replaceCodes(_ text: String) -> String {
        alnum.replaceMatches(in: code.replaceMatches(in: text, with: mark), with: mark)
    }
}
