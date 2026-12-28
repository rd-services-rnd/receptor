import Foundation
import Testing
@testable import ReceptorCore

private struct RedactVectorFile: Decodable {
    let mark: String
    let cases: [RedactVectorCase]
}

private struct RedactVectorCase: Decodable {
    let name: String
    let input: String?
    let showsCodes: Bool
    let codesResult: String?
    let hideCodesResult: String?
    let wouldHideCode: Bool
}

@Suite struct PolicyRedactTests {
    @Test func redactMatchesJvmPatternBehaviourAcrossGoldenVectors() throws {
        let fixture = try VectorFiles.decode(RedactVectorFile.self, from: "policy-redact.json")
        #expect(Redact.mark == fixture.mark)
        #expect(fixture.cases.count >= 25)

        for item in fixture.cases {
            #expect(
                Redact.codes(item.input, showsCodes: item.showsCodes) == item.codesResult,
                "\(item.name)"
            )
            #expect(
                Redact.wouldHideCode(item.input, showsCodes: item.showsCodes) == item.wouldHideCode,
                "\(item.name)"
            )
            if let input = item.input, let expectedHide = item.hideCodesResult {
                #expect(Redact.hideCodes(input) == expectedHide, "\(item.name)")
            }
        }
    }

    @Test func defaultShowsCodesHidesCodesAndLeavesPlainText() {
        #expect(
            Redact.codes("Your verification code is 482913. Don't share it.")
                == "Your verification code is [code hidden]. Don't share it."
        )
        #expect(Redact.codes("Dinner at 7 at 123 Smith St, bring $45") == "Dinner at 7 at 123 Smith St, bring $45")
        #expect(Redact.codes(nil) == nil)
        #expect(Redact.wouldHideCode("Your PIN is 9921"))
        #expect(!Redact.wouldHideCode("Your PIN is 9921", showsCodes: true))
        #expect(!Redact.wouldHideCode(nil))
    }

    @Test(arguments: [
        ("G-482913 is your Google verification code.", "G-[code hidden] is your Google verification code."),
        ("Your code is:482913", "Your code is:[code hidden]"),
        ("482913: your login code", "[code hidden]: your login code"),
        ("Log in at https://example.com/482913", "Log in at https://example.com/[code hidden]"),
        ("Your code is 482\u{2013}913", "Your code is [code hidden]"),
    ])
    func hidesCodesWhateverPunctuationTouchesThem(text: String, shown: String) {
        #expect(Redact.codes(text) == shown)
    }

    @Test(arguments: [
        "Your code expires 21/12/2026", "Login at 2026/12/21 10:30:15", "Security deposit $1,250.00",
        "Code valid for 1500 mins",
    ])
    func leavesDatesTimesAndPricesInAMessageAboutCodes(text: String) {
        #expect(Redact.codes(text) == text)
    }
}
