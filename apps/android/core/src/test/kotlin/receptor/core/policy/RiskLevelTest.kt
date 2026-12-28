package receptor.core.policy

import kotlin.test.Test
import kotlin.test.assertEquals

class RiskLevelTest {
    @Test fun levelsKeepTheirOrderLabelsAndMeanings() {
        assertEquals(listOf(
            Triple("STANDARD", "Standard", "Receptor's defaults."),
            Triple("RAISED", "Raised", "Agents run their own programs, work in more apps, or send without asking."),
            Triple("HIGH", "High", "Agents can see or use secrets, or send without asking whatever they have read."),
            Triple("SEVERE", "Severe", "Agents can change the phone's settings, or sign in to an app with its PIN."),
            Triple("HIGHEST", "Highest", "Agents can get into the phone, or every app, or change Receptor itself."),
        ), RiskLevel.entries.map { Triple(it.name, it.word, it.meaning) })
    }
}
