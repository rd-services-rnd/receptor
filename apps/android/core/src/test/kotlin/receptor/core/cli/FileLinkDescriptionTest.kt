package receptor.core.cli

import kotlin.test.Test
import kotlin.test.assertEquals

class FileLinkDescriptionTest {
    private val options = listOf("ttl", "to").map { Opt(it, "VALUE", "") }
    private val home = "/data/user/0/app/files/home"
    private val gallery = "/storage/emulated/0/DCIM"

    @Test fun `a share shows the file it will send, not the path as typed`() {
        mapOf(
            "photo.jpg" to "$gallery/photo.jpg",
            "report.pdf/.." to gallery,
            "$gallery/holiday.jpg/../../Download/passport.pdf" to "/storage/emulated/0/Download/passport.pdf",
            "~/report.pdf" to "~/report.pdf",
            "~/../other/report.pdf" to "/data/user/0/app/files/other/report.pdf",
            "$home/a b/" to "~/a b",
        ).forEach { (typed, shown) ->
            val expected = Description("Share a file", listOf("File" to shown), done = "Shared a link to ${shown.substringAfterLast('/')}")
            assertEquals(expected, share(listOf(typed), ArgumentContext(gallery, home)), typed)
        }
    }

    @Test fun `a home outside app storage is never shortened, so it can't hide where a file is`() {
        assertEquals("$gallery/photo.jpg", share(listOf("~/photo.jpg"), ArgumentContext("/", gallery)).fields.single().second)
    }

    @Test fun `a share that can't be resolved shows what was typed, with the time as typed`() {
        val unresolved = ArgumentContext(null, null)
        assertEquals(listOf("File" to "photo.jpg", "Link lasts" to " 2H "), share(listOf("photo.jpg", "--ttl= 2H "), unresolved).fields)
        assertEquals(listOf("File" to ""), share(emptyList(), unresolved).fields)
    }

    @Test fun `an upload link shows the folder it will fill`() {
        mapOf(null to "~/inbox", "~/inbox" to "~/inbox", "../Download" to "/storage/emulated/0/Download").forEach { (typed, shown) ->
            val expected = Description("Make an upload link", listOf("Into" to shown), done = "Made an upload link into $shown")
            assertEquals(expected, receive(listOfNotNull(typed?.let { "--to=$it" })), typed)
        }
    }

    private fun share(argv: List<String>, context: ArgumentContext): Description =
        FileLinkInput.parseShare(Args.parse(argv, options), context) {}.description

    private fun receive(argv: List<String>): Description =
        FileLinkInput.parseReceive(Args.parse(argv, options), ArgumentContext(gallery, home)) {}.description
}
