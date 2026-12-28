package receptor.core.items

import kotlinx.coroutines.test.runTest
import receptor.core.Exit
import receptor.core.cli.Reason
import receptor.core.changes.ContactCard
import receptor.core.changes.ContactNames
import receptor.core.changes.ContactValue
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class ContactReadsTest {
    private val sam = ContactDetails(
        ContactCard(
            7, "Sam Lee", ContactNames("Sam", "Lee", "Sammy", "Acme", "Baker"), listOf(ContactValue("mobile", "0491 570 006")),
            listOf(ContactValue("", "sam@example.com")), listOf("This phone"), 70,
        ),
        listOf(ContactValue("home", "1 Example St, Sydney")), "1990-02-03",
    )

    private var shown = sam

    private inner class Book : ContactReader {
        val searches = mutableListOf<Pair<ContactSearch, Int>>()
        var found = listOf(ContactSummary(7, "Sam Lee", listOf("0491 570 006"), listOf("sam@example.com")))
        override fun search(search: ContactSearch, limit: Int): List<ContactSummary> = found.also { searches += search to limit }.take(limit)
        override fun findDetails(id: Long) = shown.takeIf { id == 7L }
    }

    private val book = Book()
    private val phone = ReadHarness(0, listOf(ContactsSearch(book), ContactsGet(book)))

    @Test fun `the text decides whether a name, number or address is searched`() = runTest {
        for (words in listOf(emptyList(), listOf("Sam", "Lee"), listOf("+61 491 570 006"), listOf("sam@example.com"), listOf("()"))) {
            assertEquals(Exit.OK, phone.run("contacts", "search", *words.toTypedArray()))
        }
        assertEquals(
            listOf(
                ContactSearch.Everyone, ContactSearch.ByName("Sam Lee"), ContactSearch.ByPhone("+61 491 570 006"), ContactSearch.ByEmail("sam@example.com"),
                ContactSearch.ByName("()"),
            ),
            book.searches.map { it.first },
        )
    }

    @Test fun `a search has the pinned fields and says when there are more`() = runTest {
        assertEquals(Exit.OK, phone.run("contacts", "search"))
        assertEquals(ReadHarness.listPinnedFields("contacts search"), phone.rows.single().keys.toList())
        assertEquals("""{"id":7,"name":"Sam Lee","phones":["0491 570 006"],"emails":["sam@example.com"]}""", phone.rows.single().toString())
        assertEquals("", phone.error)
        book.found = List(3) { ContactSummary(it + 1L, "", emptyList(), emptyList()) }
        assertEquals(Exit.OK, phone.run("contacts", "search", "--limit", "2"))
        assertEquals(2, phone.rows.size)
        assertContains(phone.error, "there are more")
    }

    @Test fun `a one-time code in a contact's words is hidden and a phone number stays`() = runTest {
        shown = sam.copy(
            card = sam.card.copy(names = sam.card.names.copy(job = "Login code 482913"), phones = listOf(ContactValue("security code desk", "0491 570 006"))),
            addresses = listOf(ContactValue("home", "Door code 7731, 1 Example St")),
        )
        assertEquals(Exit.OK, phone.run("contacts", "get", "7"))
        val row = phone.rows.single()
        assertEquals(
            listOf("\"Login code [code hidden]\"", """["security code desk: 0491 570 006"]""", """["home: Door code [code hidden], 1 Example St"]"""),
            listOf("job", "phones", "addresses").map { row.getValue(it).toString() },
        )
    }

    @Test fun `one contact has every pinned field, with labels`() = runTest {
        assertEquals(Exit.OK, phone.run("contacts", "get", "7"))
        assertEquals(ReadHarness.listPinnedFields("contacts get"), phone.rows.single().keys.toList())
        assertEquals("""["mobile: 0491 570 006"]""", phone.rows.single().getValue("phones").toString())
        assertEquals("""["sam@example.com"]""", phone.rows.single().getValue("emails").toString())
    }

    @Test fun `an unknown id says how to find one`() = runTest {
        for (id in listOf("8", "sam")) {
            assertEquals(Reason.NOT_FOUND.exit, phone.run("contacts", "get", id))
            assertContains(phone.error, "receptor contacts search")
        }
    }
}
