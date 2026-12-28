package app.receptor.broker.gallery

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.receptor.broker.activity.items.ActivityItemLook
import app.receptor.broker.activity.items.ActivityItemOpening
import app.receptor.broker.activity.items.ActivityItemReading
import app.receptor.broker.activity.items.OpenResult
import app.receptor.broker.ui.screens.activity.ActivityItemGroup
import app.receptor.broker.ui.screens.activity.ActivityItemRow
import app.receptor.broker.ui.screens.activity.ActivityLinkCard
import app.receptor.uikit.sheet.Sheet
import app.receptor.uikit.sheet.SheetTitle
import receptor.core.abilities.AbilityId
import receptor.core.activity.ActivityLink
import receptor.core.activity.ActivityLinkState
import receptor.core.activity.LinkEnd
import receptor.core.activity.LinkEndCause
import receptor.core.files.LinkKind

private const val ENDED_AT_MS = 1_733_700_000_000L
private const val EXPIRES_AT_MS = 1_893_456_000_000L
private const val LINK_URL = "https://phone.example/f/1a2b3c4d/Lease%202027.pdf"

private val opening = ActivityItemOpening.Viewer(Intent())

private val lease = ActivityItemReading.Found(ActivityItemLook.FILE, "Lease 2027.pdf", "PDF · 1.2 MB · Documents", opening)

internal fun listItemPages(): List<GalleryPage> = listOf(
    GalleryPage("sheet-entry-link") { EntryPage("Shared a link to Lease 2027.pdf") { Item(lease); Link(ActivityLinkState.Working) } },
    GalleryPage("sheet-entry-link-shown") { EntryPage("Shared a link to Lease 2027.pdf") { Item(lease); Link(ActivityLinkState.Working, shownUrl = LINK_URL) } },
    GalleryPage("sheet-entry-link-used") {
        EntryPage("Sent Lease 2027.pdf") { Item(lease.copy(isChanged = true)); Link(ActivityLinkState.Ended(LinkEnd(LinkEndCause.USED, ENDED_AT_MS))) }
    },
    GalleryPage("sheet-entry-link-ended") {
        EntryPage("Shared a link to Lease 2027.pdf") {
            Item(ActivityItemReading.Missing(ActivityItemLook.FILE, "Lease 2027.pdf"))
            Link(ActivityLinkState.Ended(LinkEnd(LinkEndCause.OWNER, ENDED_AT_MS)))
        }
    },
    GalleryPage("sheet-entry-link-broken") {
        EntryPage("Shared a link to Lease 2027.pdf") {
            Item(ActivityItemReading.Missing(ActivityItemLook.FILE, "Lease 2027.pdf"))
            Link(ActivityLinkState.Working, isSharedVersionGone = true)
        }
    },
    GalleryPage("sheet-entry-photo") {
        EntryPage("Took a photo") { Item(ActivityItemReading.Found(ActivityItemLook.PHOTO, "beach.jpg", "JPG · 2.8 MB · Opens in your photos app", opening, picture = drawBeach())) }
    },
    GalleryPage("sheet-entry-contact") { EntryPage("Added a contact") { Item(ActivityItemReading.Found(ActivityItemLook.CONTACT, "Sam Lee", "Opens in Contacts", opening)) } },
    GalleryPage("sheet-entry-access-off") { EntryPage("Added a contact") { Item(ActivityItemReading.AccessOff(ActivityItemLook.CONTACT, AbilityId.CONTACTS)) } },
    GalleryPage("sheet-entry-items") { EntryPage("Received 4 files") { ManyItems() } },
)

@Composable
private fun EntryPage(title: String, content: @Composable () -> Unit) = Beneath {
    Sheet({}) {
        SheetTitle(title)
        Column(Modifier.fillMaxWidth()) { content() }
    }
}

@Composable
private fun Item(reading: ActivityItemReading) = ActivityItemGroup(reading.look, count = 1) { Row(reading) }

@Composable
private fun Row(reading: ActivityItemReading, problem: OpenResult? = null) = ActivityItemRow(reading, problem, onOpen = {}, findAccessAction = { "Allow access" to {} })

@Composable
private fun ManyItems() {
    val file = ActivityItemReading.Found(ActivityItemLook.FILE, "notes.txt", "TXT · 3 kB · Fixture Agent's folder", opening)
    ActivityItemGroup(ActivityItemLook.FILE, count = 4) { index ->
        when (index) {
            0 -> Row(file)
            1 -> Row(file.copy(title = "model.step"), OpenResult.NO_APP)
            2 -> Row(ActivityItemReading.Unreadable(ActivityItemLook.FILE, "report.pdf"))
            else -> Row(ActivityItemReading.NotShared(ActivityItemLook.FILE, "budget.xlsx"))
        }
    }
}

@Composable
private fun Link(state: ActivityLinkState, isSharedVersionGone: Boolean = false, shownUrl: String? = null) = ActivityLinkCard(
    ActivityLink("1a2b3c4d", GalleryAgents.SIGNED_IN, LinkKind.Known.SHARE, EXPIRES_AT_MS, isOnce = true, device = null, end = null),
    state, isSharedVersionGone, shownUrl, problem = null, onShow = {}, onCopy = {}, onEnd = {},
)

private fun drawBeach(): Bitmap = Bitmap.createBitmap(1200, 900, Bitmap.Config.ARGB_8888).also { picture ->
    val canvas = Canvas(picture)
    listOf(0xFF9CCBE8 to 0f, 0xFF3E86B0 to 420f, 0xFFE8D3A2 to 640f).forEach { (colour, top) ->
        canvas.drawRect(0f, top, 1200f, 900f, Paint().apply { color = colour.toInt() })
    }
}
