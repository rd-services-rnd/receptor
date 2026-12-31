package app.receptor.broker.upgrade

import receptor.core.ReceptorJson
import receptor.core.auth.Connection
import receptor.core.connect.SignInCollection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SaveCollectedAtTest {
    private val failures = mutableListOf<String>()

    private fun buildRow(lastUsedAt: Long, signedInAt: Long? = 6, more: String = "") =
        """{"id":"c","clientId":"client","clientName":"Agent","redirectUri":"https://agent.example/callback","grant":"g","createdAt":5,""" +
            """"lastUsedAt":$lastUsedAt,${signedInAt?.let { """"signedInAt":$it,""" }.orEmpty()}$more"path":{"type":"receptor.core.auth.SignInPath.ReceptorAddress"}}"""

    private fun read(row: String) = ReceptorJson.decodeFromString(Connection.serializer(), row)

    private fun find(row: String) = findRowWithCollectedAt(row, failures::add)

    @Test fun aConnectionUsedSinceItsLastSignInWasCollectedByThen() {
        for (row in listOf(buildRow(lastUsedAt = 9), buildRow(lastUsedAt = 9, signedInAt = null))) {
            assertEquals(read(row).copy(collectedAt = 9), read(checkNotNull(find(row))))
        }
    }

    @Test fun aConnectionNobodyHasUsedSinceItsLastSignInIsLeftForTheRelayToReport() {
        for (row in listOf(buildRow(lastUsedAt = 5), buildRow(lastUsedAt = 5, signedInAt = null), buildRow(lastUsedAt = 6))) assertNull(find(row))
        assertEquals(false, SignInCollection.hasEverCollected(read(buildRow(lastUsedAt = 5))))
        assertEquals(emptyList(), failures)
    }

    @Test fun aTimeThatIsAlreadySavedStays() = assertNull(find(buildRow(lastUsedAt = 9, more = """"collectedAt":7,""")))

    @Test fun keysThisStepDoesNotKnowAreKept() {
        assertEquals(true, checkNotNull(find(buildRow(lastUsedAt = 9, more = """"addedElsewhere":{"a":[1]},"""))).contains(""""addedElsewhere":{"a":[1]}"""))
    }

    @Test fun anUnreadableRowIsLeftAloneAndLogged() {
        val unreadable = listOf("", "{", "[]", "{}", """{"createdAt":"soon","lastUsedAt":9}""")
        unreadable.forEach { assertNull(find(it)) }
        assertEquals(unreadable.map { "Connection row unreadable during upgrade" }, failures)
    }
}
