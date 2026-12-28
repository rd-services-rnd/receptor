package app.receptor.broker.ui.screens

import app.receptor.broker.R
import app.receptor.broker.StringsXml
import app.receptor.uikit.page.BannerTone
import receptor.core.connection.HomeLinkStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import app.receptor.broker.ui.screens.home.HomeLinkHeader
import app.receptor.broker.ui.screens.home.buildHomeLinkHeader

class HomeLinkHeaderTest {
    private fun format(status: HomeLinkStatus, ownServerHost: String? = null): HomeLinkHeader? =
        buildHomeLinkHeader(status, ownServerHost) { id, arg ->
            val template = StringsXml.getText(id)
            if (arg == null) template else template.replace("%1\$s", arg)
        }

    @Test fun `normal and waiting states leave the default On header untouched`() {
        assertNull(format(HomeLinkStatus.Normal))
        assertNull(format(HomeLinkStatus.Waiting(5_000L)))
    }

    @Test fun `a failed link with a DNS reason shows Unreachable in danger tone with plain words`() {
        assertEquals(
            HomeLinkHeader(
                title = "Unreachable",
                line = "Can't find Receptor's servers on this network.",
                tone = BannerTone.Danger,
            ),
            format(HomeLinkStatus.Down("Can't find Receptor's servers on this network")),
        )
    }

    @Test fun `a failed link to the owner's own server names that server, never Receptor's`() {
        listOf("Can't find Receptor's servers on this network", null).forEach { reason ->
            assertEquals("Can't connect to relay.example.", format(HomeLinkStatus.Down(reason), "relay.example")?.line)
        }
    }

    @Test fun `a failure reason that already ends with a full stop does not get a double stop`() {
        assertEquals(
            HomeLinkHeader(
                title = "Unreachable",
                line = "Sign in again to get this phone's Receptor address.",
                tone = BannerTone.Danger,
            ),
            format(HomeLinkStatus.Down("Sign in again to get this phone's Receptor address.")),
        )
    }

    @Test fun `a failed link without a reason falls back to a plain unreachable line`() {
        assertEquals(
            HomeLinkHeader(
                title = "Unreachable",
                line = "Can't reach Receptor's servers on this network.",
                tone = BannerTone.Danger,
            ),
            format(HomeLinkStatus.Down(null)),
        )
    }

    @Test fun `an unlinked address says so and offers to link again`() {
        assertEquals(
            HomeLinkHeader(
                title = "This phone isn't linked any more",
                line = "Agents can't reach it until you link it again.",
                tone = BannerTone.Danger,
                canLinkAgain = true,
            ),
            format(HomeLinkStatus.NotLinked),
        )
    }

    @Test fun `a link stuck connecting past grace shows Connecting in ask tone`() {
        assertEquals(
            HomeLinkHeader(
                title = "Connecting\u2026",
                line = "Agents can't reach this phone yet.",
                tone = BannerTone.Ask,
            ),
            format(HomeLinkStatus.Connecting),
        )
    }

    @Test fun `the home link strings exist in strings xml`() {
        assertEquals("Unreachable", StringsXml.getText(R.string.home_link_unreachable))
        assertEquals("Connecting\u2026", StringsXml.getText(R.string.home_link_connecting))
        assertEquals("%1\$s.", StringsXml.getText(R.string.home_link_down_reason))
        assertEquals("Can't reach Receptor's servers on this network.", StringsXml.getText(R.string.home_link_down))
        assertEquals("Agents can't reach this phone yet.", StringsXml.getText(R.string.home_link_connecting_line))
    }
}
