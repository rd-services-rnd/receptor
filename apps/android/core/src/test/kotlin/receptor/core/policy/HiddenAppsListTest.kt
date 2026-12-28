package receptor.core.policy

import kotlin.test.Test
import kotlin.test.assertEquals

class HiddenAppsListTest {
    private val installed = setOf("mail", "bank", "notes", "maps")

    private fun build(
        allowed: Set<String> = emptySet(),
        declined: Set<String> = emptySet(),
        handHidden: Set<String> = emptySet(),
        pinned: Set<String> = emptySet(),
    ) = HiddenAppsList.build(allowed, declined, handHidden, pinned, { it in installed })

    @Test fun `an installed app with a rule is listed and an uninstalled one is not`() {
        assertEquals(listOf("mail"), build(allowed = setOf("mail", "gone.app")).allowed)
        assertEquals(listOf("maps"), build(declined = setOf("maps", "gone.app")).notAllowed)
    }

    @Test fun `an uninstalled app with a saved PIN stays listed so its PIN can be deleted`() {
        assertEquals(listOf("mail", "gone.app"), build(allowed = setOf("mail", "gone.app"), pinned = setOf("gone.app")).allowed)
    }

    @Test fun `an app the owner didn't allow is listed apart from the allowed ones`() {
        val list = build(allowed = setOf("mail"), declined = setOf("maps"))
        assertEquals(listOf("mail"), list.allowed)
        assertEquals(listOf("maps"), list.notAllowed)
    }

    @Test fun `an app with a saved PIN and no rule is listed as not allowed`() {
        val list = build(allowed = setOf("mail"), pinned = setOf("notes"))
        assertEquals(listOf("mail"), list.allowed)
        assertEquals(listOf("notes"), list.notAllowed)
    }

    @Test fun `a hand hidden app is listed while installed or while it has a saved PIN`() {
        assertEquals(listOf("notes"), build(handHidden = setOf("notes", "gone.app")).handHidden)
        assertEquals(listOf("notes", "gone.app"), build(handHidden = setOf("notes", "gone.app"), pinned = setOf("gone.app")).handHidden)
        assertEquals(emptyList(), build(handHidden = setOf("gone.app"), pinned = setOf("gone.app")).notAllowed)
    }

    @Test fun hiddenRulesAppearOnlyInTheHiddenSection() {
        val list = build(allowed = setOf("mail"), declined = setOf("maps"), handHidden = setOf("mail", "maps"))
        assertEquals(HiddenAppsList(emptyList(), emptyList(), listOf("mail", "maps")), list)
    }

    @Test fun `no app is listed twice in one section`() {
        val list = build(
            allowed = setOf("mail"), handHidden = setOf("bank", "gone.bank"),
            pinned = setOf("mail", "bank", "gone.bank"),
        )
        assertEquals(listOf("mail"), list.allowed)
        assertEquals(emptyList(), list.notAllowed)
        assertEquals(listOf("bank", "gone.bank"), list.handHidden)
    }
}
