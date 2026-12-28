package receptor.core.prefs

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import receptor.core.ReceptorJson

@Serializable
data class StoredPerson(val name: String, val number: String)

object StoredPeople {
    private val listSerializer = ListSerializer(StoredPerson.serializer())

    fun toStored(people: List<StoredPerson>): String =
        ReceptorJson.encodeToString(listSerializer, people.sortedBy { it.name.lowercase() })

    fun parse(stored: String?, recordInputFailure: (String) -> Unit): List<StoredPerson> {
        if (stored.isNullOrBlank()) return emptyList()
        val people = runCatching { ReceptorJson.decodeFromString(listSerializer, stored) }.getOrNull()
        if (people == null) recordInputFailure("Invalid stored people list")
        return people.orEmpty()
    }
}
