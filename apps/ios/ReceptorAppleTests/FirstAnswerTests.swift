import Testing
@testable import Receptor

struct FirstAnswerTests {
    @Test func theFirstAnswerIsReturned() async {
        let answer = await FirstAnswer.wait { answer in answer(7) }

        #expect(answer == 7)
    }

    @Test func aSecondAnswerIsIgnored() async {
        let answer = await FirstAnswer.wait { answer in
            answer("first")
            answer("second")
        }

        #expect(answer == "first")
    }

    @Test func answersFromManyThreadsAtOnceReturnOne() async {
        for _ in 0..<50 {
            let answer: Int = await FirstAnswer.wait { answer in
                for number in 0..<4 {
                    Task.detached { answer(number) }
                }
            }

            #expect((0..<4).contains(answer))
        }
    }
}
