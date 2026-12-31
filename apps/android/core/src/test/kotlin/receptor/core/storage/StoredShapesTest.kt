package receptor.core.storage

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.ReceptorJson
import receptor.core.auth.AuthCode
import receptor.core.auth.Connection
import receptor.core.auth.OAuthClient
import receptor.core.auth.RefreshReplay
import receptor.core.auth.TokenRecord
import receptor.core.prefs.StoredAgent
import receptor.core.prefs.StoredModule
import receptor.core.prefs.StoredModuleAbility
import receptor.core.prefs.StoredPerson
import receptor.core.prefs.StoredSandbox
import receptor.core.prefs.StoredWideAccess
import receptor.core.setup.SetupAttempt
import receptor.core.setup.SetupChoice
import receptor.core.setup.SetupPlace
import receptor.core.shared.SharedItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StoredShapesTest {
    private val shapes = listOf(
        StoredShape(OAuthClient.serializer(), setOf("clientId", "clientName", "redirectUris", "createdAt")),
        StoredShape(Connection.serializer(), setOf("id", "clientId", "clientName", "redirectUri", "grant", "createdAt", "lastUsedAt")),
        StoredShape(AuthCode.serializer(), setOf("codeHash", "connectionId", "clientId", "redirectUri", "codeChallenge", "expiresAt")),
        StoredShape(TokenRecord.serializer(), setOf("tokenHash", "kind", "connectionId", "resource", "expiresAt")),
        StoredShape(RefreshReplay.serializer(), setOf("successorAccessHash", "successorRefreshHash", "sealedReply")),
        StoredShape(StoredAgent.serializer(), setOf("mode", "asksEveryStep", "acts", "anyApp", "asking", "asksAfterReading", "code", "internet")),
        StoredShape(StoredWideAccess.serializer(), setOf("checkInAtMs")),
        StoredShape(StoredSandbox.serializer(), setOf("slot", "uid", "id")),
        StoredShape(SharedItem.serializer(), setOf("id", "name", "isFolder", "uri", "connectionIds")),
        StoredShape(SetupPlace.serializer(), emptySet()),
        StoredShape(SetupAttempt.serializer(), emptySet()),
        StoredShape(SetupChoice.Asked.serializer(), setOf("question")),
        StoredShape(SetupChoice.App.serializer(), setOf("client")),
        StoredShape(StoredPerson.serializer(), setOf("name", "number")),
        StoredShape(StoredModule.serializer(), setOf("packageName", "installedAtMs", "moduleId", "signerDigests", "declarationHash", "interfaces", "abilities", "state")),
        StoredShape(StoredModuleAbility.serializer(), setOf("id", "target", "tier")),
    )

    @Test fun storedClassesRequireOnlyTheFieldsTheyHadWhenTheirRowsWereWritten() {
        for (shape in shapes) assertEquals(shape.requiredFields, shape.listRequiredFields(), "${shape.serializer.descriptor.serialName}: ${StoredShape.NEW_FIELD_RULE}")
    }

    @Test fun storedJsonIgnoresKeysItDoesNotKnowAndReadsAMissingNullableFieldAsNull() {
        assertTrue(ReceptorJson.configuration.ignoreUnknownKeys)
        assertFalse(ReceptorJson.configuration.explicitNulls)
        val row = buildJsonObject {
            put("codeHash", "h"); put("connectionId", "c"); put("clientId", "client"); put("redirectUri", "https://agent.example/callback")
            put("codeChallenge", "challenge"); put("expiresAt", 1); put("addedByALaterBuild", true)
        }
        assertEquals(
            AuthCode("h", "c", "client", "https://agent.example/callback", "challenge", null, 1),
            ReceptorJson.decodeFromString(AuthCode.serializer(), row.toString()),
        )
    }
}
