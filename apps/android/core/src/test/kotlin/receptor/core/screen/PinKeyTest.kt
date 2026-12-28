package receptor.core.screen

import kotlin.test.Test
import kotlin.test.assertEquals

class PinKeyTest {
    @Test fun lockAndAppKeysKeepTheirDifferentMatchingRules() {
        val labels = listOf(null, "", " ", "0", "1", "9", "1 ABC", "1ABC", "1 AAAAA", "1 AAAAAA",
            "12", "1\nABC", "1\tABC", " 1 ", "١", "１", "one", "1\u00a0ABC", "1-", "1٢", "\u00001\u0000")
        val ids = listOf(null, "", "com.android.systemui:id/key1", "other:id/key0", ":id/digit_text", "key1", ":id/key１")
        val digits = ('0'..'9').toList() + listOf('١', '１', 'x')
        for (id in ids) for (text in labels) for (description in labels) for (digit in digits) {
            val label = (text ?: description)?.trim().orEmpty()
            val expectedLock = id.orEmpty().endsWith(":id/key$digit") ||
                id.orEmpty().endsWith(":id/digit_text") && label == "$digit" ||
                (label.length <= 6 && label.firstOrNull() == digit && (label.length == 1 || !label[1].isDigit()))
            val expectedApp = label == "$digit" ||
                (label.length in 2..6 && label[0] == digit && !label[1].isDigit() && label[1].isWhitespace())
            val key = PinKey(id, text ?: description)
            assertEquals(expectedLock, key.matchesLockDigit(digit))
            assertEquals(expectedApp, key.matchesAppDigit(digit))
        }
    }
}
