package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import app.receptor.broker.activity.toPausePlaceText
import receptor.core.policy.PausedBy
import kotlin.test.Test
import kotlin.test.assertEquals
import app.receptor.broker.ui.screens.home.buildPausedLine

class HomePausedLineTest {
    private fun build(pausedBy: PausedBy, pausedAtMs: Long) =
        buildPausedLine(pausedBy, pausedAtMs, { "4:05 pm" }) { id, args -> StringsXml.getText(id).format(*args.toTypedArray()) }

    @Test fun pausingInTheAppNamesTheTimeAndThePlace() {
        assertEquals(
            "Paused at 4:05 pm in the app. Agents can't use this phone.",
            build(PausedBy.OwnerHere, 1_700_000_000_000L),
        )
    }

    @Test fun pausingFromAnotherPlaceNamesTheTimeAndThePlace() {
        assertEquals(
            "Paused at 4:05 pm from the dashboard. Agents can't use this phone.",
            build(PausedBy.OwnerFrom("the dashboard"), 1_700_000_000_000L),
        )
    }

    @Test fun anUnrecordedPauseTimeIsLeftOutRatherThanShownAsTheEpoch() {
        assertEquals(
            "Paused in the app. Agents can't use this phone.",
            build(PausedBy.OwnerHere, 0L),
        )
        assertEquals(
            "Paused from the dashboard. Agents can't use this phone.",
            build(PausedBy.OwnerFrom("the dashboard"), 0L),
        )
    }

    @Test fun homeAndActivityNameThePlaceOfAPauseInTheSameWords() {
        fun text(id: Int, args: List<Any>) = StringsXml.getText(id).format(*args.toTypedArray())
        assertEquals("Paused Receptor (in the app)", text(R.string.feed_paused_receptor, listOf(toPausePlaceText(PausedBy.OwnerHere, ::text))))
        assertEquals("Paused Receptor (from Quick Settings)", text(R.string.feed_paused_receptor, listOf(toPausePlaceText(PausedBy.OwnerFrom("Quick Settings"), ::text))))
        assertEquals(
            "Paused from Quick Settings. Agents can't use this phone.",
            build(PausedBy.OwnerFrom("Quick Settings"), 0L),
        )
    }
}
