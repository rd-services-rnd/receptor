package receptor.core.changes

import kotlinx.coroutines.test.runTest
import receptor.core.Exit
import receptor.core.cli.Outbound
import receptor.core.cli.Reason
import receptor.core.cli.Reasons
import receptor.core.policy.AgentMode
import receptor.core.policy.Answer
import receptor.core.policy.RequestKind
import receptor.core.policy.RequestWarning
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class ContactCommandsTest {
    private val mobile = ContactValue("mobile", "0491 570 006", listOf(11, 12))
    private val work = ContactValue("work", "sam@example.com", listOf(13))
    private val sam = ContactCard(7, "Sam Lee", ContactNames("Sam", "Lee", job = "Baker"), listOf(mobile), listOf(work), listOf("sam@example.com"), 70)

    private inner class Book : ContactStore {
        val cards = mutableMapOf(sam.id to sam)
        val writes = mutableListOf<Any>()
        var isMissing = false
        var isDeleteRefused = false
        override fun find(id: Long) = cards[id].takeUnless { isMissing }
        override fun findAccountForNew() = ContactAccount.ON_PHONE
        override fun add(draft: ContactDraft): Long = 8L.also { writes += draft }
        override fun edit(card: ContactCard, edits: ContactEdits) { writes += edits }
        override fun delete(card: ContactCard) {
            if (isDeleteRefused) throw Reasons.fail(Reason.FAILED, "Couldn't delete it.")
            writes += card.id
        }
    }

    private val book = Book()
    private val phone = ChangeHarness { audit -> listOf(ContactsAdd(audit, book), ContactsEdit(audit, book), ContactsDelete(audit, book)) }

    @Test fun `a mode that asks asks before a change`() = runTest {
        for ((mode, kind) in listOf(AgentMode.ASK_ME_FIRST to RequestKind.STEP, AgentMode.CAREFUL to RequestKind.OUTBOUND)) {
            phone.mode = mode
            phone.requests.clear()
            assertEquals(Exit.OK, phone.run("contacts", "delete", "7"))
            assertEquals(listOf(kind to RequestWarning.IRREVERSIBLE), phone.requests.map { it.kind to it.warning })
        }
        assertEquals(listOf<Any>(7L, 7L), book.writes)
    }

    @Test fun `a mode that acts freely changes contacts without asking`() = runTest {
        for (mode in listOf(AgentMode.TRUSTED, AgentMode.AUTOPILOT, AgentMode.FULL_ACCESS)) {
            phone.mode = mode
            assertEquals(Exit.OK, phone.run("contacts", "delete", "7"))
        }
        assertEquals(emptyList(), phone.requests)
        assertEquals(listOf<Any>(7L, 7L, 7L), book.writes)
        assertEquals(List(3) { Outbound.CHANGES }, phone.unasked)
    }

    @Test fun `an unasked change that failed leaves no notice`() = runTest {
        phone.mode = AgentMode.TRUSTED
        book.isDeleteRefused = true
        assertEquals(Exit.FAILED, phone.run("contacts", "delete", "7"))
        assertEquals(emptyList(), phone.unasked)
    }

    @Test fun `after reading other people's words trusted asks and autopilot does not`() = runTest {
        phone.markReadOtherPeoplesWords()
        phone.mode = AgentMode.TRUSTED
        assertEquals(Exit.OK, phone.run("contacts", "delete", "7"))
        assertEquals(1, phone.requests.size)
        phone.mode = AgentMode.AUTOPILOT
        assertEquals(Exit.OK, phone.run("contacts", "delete", "7"))
        assertEquals(1, phone.requests.size)
    }

    @Test fun `read only refuses without asking or reading`() = runTest {
        phone.mode = AgentMode.READ_ONLY
        book.isMissing = true
        assertEquals(Exit.DENIED, phone.run("contacts", "delete", "7"))
        assertEquals(emptyList(), phone.requests)
        assertEquals(emptyList(), book.writes)
    }

    @Test fun `adding shows every value and saves exactly that`() = runTest {
        assertEquals(Exit.OK, phone.run("contacts", "add", "--given", "Ana", "--family", "Diaz", "--org", "Acme", "--phone", "mobile:0491 570 156", "--email", "ana@example.com"))
        assertEquals(
            mapOf(
                "Contact" to "Ana Diaz", "First name" to "Ana", "Last name" to "Diaz", "Company" to "Acme",
                "Phone" to "mobile: 0491 570 156", "Email" to "other: ana@example.com", "Saved in" to "This phone",
            ),
            phone.fields,
        )
        val draft = ContactDraft(
            ContactNames("Ana", "Diaz", organisation = "Acme"), listOf(ContactEntry(ContactLabel.MOBILE, "0491 570 156")),
            listOf(ContactEntry(ContactLabel.OTHER, "ana@example.com")), ContactAccount.ON_PHONE,
        )
        assertEquals(listOf<Any>(draft), book.writes)
        assertEquals("""{"id":8,"name":"Ana Diaz"}""", phone.output)
        val entry = phone.getLastAudit()
        assertEquals(listOf("contacts.add", "Ana Diaz", "ok"), listOf(entry.action, entry.detail, entry.outcome))
    }

    @Test fun `editing shows now and new and leaves the rest alone`() = runTest {
        assertEquals(Exit.OK, phone.run("contacts", "edit", "7", "--job", "", "--remove-phone", "0491 570 006", "--add-phone", "home:03 7010 0000"))
        assertEquals(
            mapOf(
                "Contact" to "Sam Lee", "Job title" to "Now: Baker\nNew: None",
                "Phone" to "Now: mobile: 0491 570 006\nNew: home: 03 7010 0000",
            ),
            phone.fields,
        )
        assertEquals(
            listOf<Any>(ContactEdits(ContactNames("Sam", "Lee"), listOf(ContactEntry(ContactLabel.HOME, "03 7010 0000")), emptyList(), listOf(mobile))),
            book.writes,
        )
    }

    @Test fun `a contact that changes while the owner decides is left alone`() = runTest {
        for (words in listOf(arrayOf("contacts", "delete", "7"), arrayOf("contacts", "edit", "7", "--given", "Max"))) {
            book.cards[7] = sam
            phone.onAsk = { book.cards[7] = sam.copy(phones = emptyList()); Answer.APPROVED }
            assertEquals(Exit.FAILED, phone.run(*words))
            assertContains(phone.error, "changed while the owner was asked")
            assertEquals("failed", phone.getLastAudit().outcome)
        }
        assertEquals(emptyList(), book.writes)
    }

    @Test fun `a no changes nothing and is recorded`() = runTest {
        phone.onAsk = { Answer.DECLINED }
        assertEquals(Exit.DENIED, phone.run("contacts", "delete", "7"))
        assertEquals(emptyList(), book.writes)
        assertEquals("refused", phone.getLastAudit().outcome)
    }

    @Test fun `requests that can't work never reach the owner`() = runTest {
        book.cards[9] = sam.copy(id = 9, editableRawId = null)
        book.cards[10] = sam.copy(id = 10, phones = listOf(mobile.copy(canRemove = false)))
        val refused = listOf(
            "contacts delete 5", "contacts delete x", "contacts delete", "contacts edit 7", "contacts edit 7 --given Sam", "contacts edit 9 --given Max",
            "contacts edit 10 --remove-phone 0491_570_006", "contacts edit 7 --remove-phone 123", "contacts edit 7 --add-email sam@example.com",
            "contacts edit 7 --given= --family=", "contacts add", "contacts add --nickname Sam", "contacts add --given Sam --phone boat:123",
            "contacts add --given Sam --email nope", "contacts add Sam",
        )
        for (line in refused) {
            val code = phone.run(*line.split(' ').map { it.replace('_', ' ') }.toTypedArray())
            assertContains(REFUSED, code, "$line gave $code ${phone.error}")
        }
        assertEquals(emptyList(), phone.requests)
        assertEquals(emptyList(), book.writes)
    }

    @Test fun `hidden characters in a saved name are shown to the owner`() = runTest {
        book.cards[7] = sam.copy(name = "Sam\nLee")
        phone.run("contacts", "delete", "7")
        assertEquals(false, '\n' in phone.fields.getValue("Contact"))
    }

    private companion object {
        val REFUSED = setOf(Exit.USAGE, Exit.FAILED, Exit.UNAVAILABLE)
    }
}
