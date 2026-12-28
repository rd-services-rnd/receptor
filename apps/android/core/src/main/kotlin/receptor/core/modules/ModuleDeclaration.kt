package receptor.core.modules

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import receptor.core.modules.ModuleDeclarationFailure.Field
import receptor.core.modules.ModuleDeclarationFailure.Reason
import receptor.core.sandbox.SandboxSlot
import receptor.core.sha256Hex
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.util.Collections

class ModuleDeclaration private constructor(
    val id: String,
    interfaces: Set<ModuleInterface>,
    abilities: Map<String, ModuleAbility>,
    val slot: SandboxSlot?,
    requires: Set<ModuleInterface>,
    val settings: DeclaredSettings,
    val guides: List<DeclaredGuide>,
) {
    val interfaces: Set<ModuleInterface> = Collections.unmodifiableSet(interfaces)
    val requires: Set<ModuleInterface> = Collections.unmodifiableSet(requires)
    val abilities: Map<String, ModuleAbility> = Collections.unmodifiableMap(abilities)

    val hash: String = declarationHash(includeGuideContent = true)
    val approvalHash: String = if (guides.isEmpty()) hash else declarationHash(includeGuideContent = false)

    fun matchesApproval(value: String) = value == approvalHash || value == hash

    private fun declarationHash(includeGuideContent: Boolean) = sha256Hex(buildJsonObject {
        put(Field.VERSION.key, ModuleDeclarationLimits.VERSION)
        put(Field.ID.key, id)
        put(Field.INTERFACES.key, interfaces.toSortedJson())
        if (requires.isNotEmpty()) put(Field.REQUIRES.key, requires.toSortedJson())
        put(Field.ABILITIES.key, JsonArray(abilities.values.sortedBy { it.id }.map { ability ->
            buildJsonObject {
                put(Field.ID.key, ability.id)
                put(Field.TITLE.key, ability.title)
                put(Field.DESCRIPTION.key, ability.description)
                put(Field.INTERFACE.key, ability.target.key)
                put(Field.TIER.key, ability.tier.key)
            }
        }))
        settings.writeTo(this)
        if (guides.isNotEmpty()) put(Field.GUIDES.key, JsonArray(guides.map { it.toJson(includeGuideContent) }))
        slot?.let { put(Field.SLOT.key, it.key) }
    }.toString())

    override fun equals(other: Any?): Boolean = other is ModuleDeclaration &&
        id == other.id && interfaces == other.interfaces && abilities == other.abilities && slot == other.slot &&
        requires == other.requires && settings == other.settings && hash == other.hash

    override fun hashCode(): Int = hash.hashCode()

    private fun Set<ModuleInterface>.toSortedJson() = JsonArray(map { it.key }.sorted().map(::JsonPrimitive))

    companion object {
        private val positiveInteger = Regex("^[1-9][0-9]*$")

        fun parseUtf8(bytes: ByteArray): ModuleDeclaration {
            if (bytes.size > ModuleDeclarationLimits.MAX_BYTES) fail(Field.DOCUMENT, Reason.LIMIT)
            val json = try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString()
            } catch (_: CharacterCodingException) {
                fail(Field.DOCUMENT, Reason.INVALID)
            }
            return parse(json)
        }

        fun combine(declarations: List<ModuleDeclaration>): ModuleDeclaration {
            if (declarations.isEmpty()) fail(Field.DOCUMENT, Reason.MISSING)
            if (declarations.size == 1) return declarations.single()
            val first = declarations.first()
            val interfaces = linkedSetOf<ModuleInterface>()
            val requires = linkedSetOf<ModuleInterface>()
            val abilities = linkedMapOf<String, ModuleAbility>()
            for (declaration in declarations) {
                if (declaration.id != first.id) fail(Field.ID, Reason.INVALID)
                if (declaration.slot != first.slot) fail(Field.SLOT, Reason.INVALID)
                for (iface in declaration.interfaces) {
                    if (!interfaces.add(iface)) fail(Field.INTERFACES, Reason.DUPLICATE)
                }
                for ((abilityId, ability) in declaration.abilities) {
                    if (abilities.put(abilityId, ability) != null) fail(Field.ABILITIES, Reason.DUPLICATE)
                }
                requires.addAll(declaration.requires)
            }
            requireNoneServedByItself(requires, interfaces)
            return ModuleDeclaration(first.id, interfaces, abilities, first.slot, requires, DeclaredSettings.combine(declarations.map { it.settings }),
                DeclaredGuide.combine(declarations.flatMap { it.guides }))
        }

        fun parse(json: String): ModuleDeclaration {
            val declaration = ModuleJson.parse(json)
            val version = declaration.required(Field.VERSION) as? JsonPrimitive ?: fail(Field.VERSION, Reason.INVALID)
            if (version.isString || !positiveInteger.matches(version.content)) fail(Field.VERSION, Reason.INVALID)
            if (version.content.toIntOrNull() != ModuleDeclarationLimits.VERSION) fail(Field.VERSION, Reason.UNSUPPORTED)

            val id = declaration.readString(Field.ID, ModuleDeclarationLimits.MAX_ID_CHARS, ModuleDeclarationLimits.moduleIdPattern)
            val interfaceEntries = declaration.readArray(Field.INTERFACES, ModuleDeclarationLimits.MAX_INTERFACES)
            val interfaces = interfaceEntries
                .map { parseInterface(it.parseString(Field.INTERFACES, ModuleDeclarationLimits.MAX_INTERFACE_KEY_CHARS), Field.INTERFACES) }
                .toSet()
            if (interfaces.isEmpty()) fail(Field.INTERFACES, Reason.INVALID)
            if (interfaces.size != interfaceEntries.size) {
                fail(Field.INTERFACES, Reason.DUPLICATE)
            }

            val requires = parseRequires(declaration, interfaces)

            val abilities = declaration.readArray(Field.ABILITIES, ModuleDeclarationLimits.MAX_ABILITIES).map {
                parseAbility(it as? JsonObject ?: fail(Field.ABILITIES, Reason.INVALID), interfaces)
            }
            val abilitiesById = abilities.associateBy(ModuleAbility::id)
            if (abilitiesById.size != abilities.size) fail(Field.ABILITIES, Reason.DUPLICATE)

            val slot = declaration[Field.SLOT.key]?.let {
                if (ModuleInterface.Standard.CODE.version !in interfaces) fail(Field.SLOT, Reason.INVALID)
                val key = it.parseString(Field.SLOT, SandboxSlot.entries.maxOf { slot -> slot.key.length })
                SandboxSlot.findByKey(key) ?: fail(Field.SLOT, Reason.INVALID)
            }
            return ModuleDeclaration(id, interfaces, abilitiesById, slot, requires, DeclaredSettings.parse(declaration, interfaces, slot != null),
                DeclaredGuide.parse(declaration, interfaces, slot != null))
        }

        private fun parseRequires(declaration: JsonObject, interfaces: Set<ModuleInterface>): Set<ModuleInterface> {
            if (Field.REQUIRES.key !in declaration) return emptySet()
            val entries = declaration.readArray(Field.REQUIRES, ModuleDeclarationLimits.MAX_REQUIRES)
            val requires = entries
                .map { parseInterface(it.parseString(Field.REQUIRES, ModuleDeclarationLimits.MAX_INTERFACE_KEY_CHARS), Field.REQUIRES) }
                .toSet()
            if (requires.size != entries.size) fail(Field.REQUIRES, Reason.DUPLICATE)
            requireNoneServedByItself(requires, interfaces)
            return requires
        }

        private fun requireNoneServedByItself(requires: Set<ModuleInterface>, interfaces: Set<ModuleInterface>) {
            if (requires.any { it in interfaces }) fail(Field.REQUIRES, Reason.INVALID)
        }

        private fun parseAbility(ability: JsonObject, interfaces: Set<ModuleInterface>): ModuleAbility {
            val id = ability.readString(Field.ID, ModuleDeclarationLimits.MAX_ABILITY_ID_CHARS, ModuleDeclarationLimits.abilityIdPattern)
            val title = ability.readString(Field.TITLE, ModuleDeclarationLimits.MAX_TITLE_CODE_POINTS, ModuleDeclarationLimits.displayTextPattern)
            val description = ability.readString(Field.DESCRIPTION, ModuleDeclarationLimits.MAX_DESCRIPTION_CODE_POINTS, ModuleDeclarationLimits.displayTextPattern)
            val target = parseInterface(ability.required(Field.INTERFACE).parseString(Field.INTERFACE, ModuleDeclarationLimits.MAX_INTERFACE_KEY_CHARS), Field.INTERFACE)
            if (target !in interfaces) fail(Field.INTERFACE, Reason.INVALID)
            val tier = ability.required(Field.TIER).parseString(Field.TIER, ModuleAbility.Tier.entries.maxOf { it.key.length })
            val parsedTier = ModuleAbility.Tier.entries.find { it.key == tier } ?: fail(Field.TIER, Reason.INVALID)
            return ModuleAbility(id, title, description, target, parsedTier)
        }

        private fun parseInterface(value: String, field: Field): ModuleInterface {
            if (!ModuleDeclarationLimits.interfacePattern.matches(value)) fail(field, Reason.INVALID)
            val major = value.substringAfter('/').toLongOrNull()
            if (major == null || major > ModuleDeclarationLimits.MAX_INTERFACE_MAJOR) fail(field, Reason.LIMIT)
            return ModuleInterface(value.substringBefore('/'), major.toInt())
        }

    }
}

internal fun JsonObject.required(field: Field) = this[field.key] ?: fail(field, Reason.MISSING)

internal fun JsonObject.readArray(field: Field, maxItems: Int): JsonArray {
    val array = required(field) as? JsonArray ?: fail(field, Reason.INVALID)
    if (array.size > maxItems) fail(field, Reason.LIMIT)
    return array
}

internal fun JsonObject.readString(field: Field, maxCodePoints: Int, pattern: Regex): String {
    val string = required(field).parseString(field, maxCodePoints)
    if (!pattern.matches(string)) fail(field, Reason.INVALID)
    return string
}

internal fun JsonElement.parseString(field: Field, maxCodePoints: Int): String {
    val string = (this as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: fail(field, Reason.INVALID)
    if (string.codePointCount(0, string.length) > maxCodePoints) fail(field, Reason.LIMIT)
    if (string.isBlank() || !Charsets.UTF_8.newEncoder().canEncode(string)) fail(field, Reason.INVALID)
    return string
}

internal fun fail(field: Field, reason: Reason): Nothing = throw ModuleDeclarationFailure(field, reason)
