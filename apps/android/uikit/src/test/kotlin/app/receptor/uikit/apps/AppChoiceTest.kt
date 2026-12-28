package app.receptor.uikit.apps

import kotlin.test.Test
import kotlin.test.assertEquals

class AppChoiceTest {
    @Test fun appsThatShareALauncherLabelShowTheirPackageNameAndOthersDoNot() {
        val bank = AppChoice("com.example.bank", "Bank")
        val work = AppChoice("com.example.work.bank", "bank")
        val mail = AppChoice("com.example.mail", "Mail")

        assertEquals(
            listOf(PickerLine(bank, true), PickerLine(work, true), PickerLine(mail, false)),
            toPickerLines(listOf(bank, work, mail)),
        )
    }

    @Test fun appsWithUniqueLabelsShowOnlyTheirLabel() {
        assertEquals(listOf(false, false), toPickerLines(listOf(AppChoice("a.one", "One"), AppChoice("a.two", "Two"))).map { it.hasSharedLabel })
    }

    @Test fun searchingFindsPartOfANameInAnyCaseAndKeepsItsPackageNote() {
        val lines = toPickerLines(listOf(AppChoice("a.one", "Example Bank"), AppChoice("a.two", "example bank"), AppChoice("a.three", "Mail")))
        assertEquals(listOf("a.one", "a.two"), filterByName(lines, " BANK ").map { it.choice.packageName })
        assertEquals(listOf(true, true), filterByName(lines, "bank").map { it.hasSharedLabel })
        assertEquals(lines, filterByName(lines, ""))
    }
}
