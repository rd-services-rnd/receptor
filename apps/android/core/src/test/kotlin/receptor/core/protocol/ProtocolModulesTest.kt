package receptor.core.protocol

import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import receptor.core.audit.AuditAction
import receptor.core.modules.DeclaredSettings
import receptor.core.modules.ModuleAbility
import receptor.core.modules.ModuleDeclarationFailure.Field
import receptor.core.modules.ModuleDeclarationLimits as Limits
import receptor.core.modules.ModuleInterface
import receptor.core.modules.ModuleProtocol
import receptor.core.modules.pin.PinSink
import receptor.core.modules.pin.PinCall
import receptor.core.modules.pin.PinEntryPage
import receptor.core.modules.pin.PinLimits
import receptor.core.modules.screen.NodeFlag
import receptor.core.modules.screen.ScreenCall
import receptor.core.modules.screen.ScreenEvent
import receptor.core.modules.screen.ScreenLimits
import receptor.core.modules.screen.ScreenRefusal
import receptor.core.modules.screen.ScreenReply.SetupStatus.AvoidList
import receptor.core.modules.screen.WindowType
import receptor.core.sandbox.CodeRunRequest
import receptor.core.sandbox.CodeSandboxLimits
import receptor.core.sandbox.SandboxBinder
import receptor.core.sandbox.SandboxCall
import receptor.core.sandbox.SandboxCallRules
import receptor.core.sandbox.SandboxLaunch
import receptor.core.sandbox.SandboxReply
import receptor.core.sandbox.SandboxSlot
import receptor.core.sandbox.SandboxTrigger
import receptor.core.wire.CodeAttach
import receptor.core.wire.CodeCommandHello
import receptor.core.wire.Wire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProtocolModulesTest {
    private val file = ProtocolFiles.getObject("modules.json")
    private val declaration = file.getValue("declaration").jsonObject
    private val schema = declaration.getValue("schema").jsonObject
    private val fields = schema.getValue("properties").jsonObject
    private val interfaces = file.getValue("interfaces").jsonObject

    @Test fun pinCallsAndLimitsMatchTheContract() {
        val pin = interfaces.getValue(ModuleInterface.Standard.SCREEN_PIN.version.key).jsonObject
        val calls = pin.getValue("calls").jsonObject
        assertEquals(PinCall.entries.map { it.key }.toSet(), calls.keys)
        for (call in PinCall.entries) {
            val wire = calls.getValue(call.key).jsonObject
            assertEquals(call.code, wire.number("code"))
            assertEquals(call.tier.key, wire.string("tier"))
        }
        val limits = pin.getValue("limits").jsonObject
        assertEquals(PinLimits.PLACE_TTL_MS, limits.number("placeTtlMs").toLong())
        assertEquals(PinLimits.PLACE_MAX_CHARS, limits.number("placeMaxChars"))
        assertEquals(PinLimits.LABEL_MAX_CODE_POINTS, limits.number("labelMaxCodePoints"))
        assertEquals(PinLimits.MAX_SAVED_PINS, limits.number("savedMaxEntries"))
        assertEquals(PinLimits.MIN_DIGITS, limits.number("pinMinDigits"))
        assertEquals(PinLimits.MAX_DIGITS, limits.number("pinMaxDigits"))
        val settingsPage = pin.getValue("settingsPage").jsonObject
        assertEquals(PinEntryPage.EXTRA, settingsPage.string("extra"))
        assertEquals(PinEntryPage.LOCK_SCREEN, settingsPage.string("lockScreen"))
        assertEquals(mapOf(
            "find_pin_place" to (setOf("package", "nodes", "windows") to setOf("field", "keys", "label", "ask", "place")),
            "type_pin" to (setOf("place") to emptySet()),
            "forget_pin" to (setOf("target") to emptySet()),
            "list_pins" to (emptySet<String>() to setOf("pins")),
        ), calls.mapValues { (_, value) ->
            val call = value.jsonObject
            call.getValue("request").jsonObject.keys to call.getValue("reply").jsonObject.keys
        })
        val sink = file.getValue(PinSink.DESCRIPTOR).jsonObject.getValue("type").jsonObject
        assertEquals(PinSink.TYPE, sink.number("code"))
        assertEquals(setOf("pin"), sink.getValue("request").jsonObject.keys)
        assertTrue(sink.getValue("reply").jsonObject.isEmpty())
        assertTrue(calls.getValue("type_pin").jsonObject.getValue("takesBinder").jsonPrimitive.boolean)
        val list = calls.getValue(PinCall.LIST_PINS.key).jsonObject
        assertEquals("PinEntry[]", list.getValue("reply").jsonObject.string("pins"))
        val listed = pin.getValue("shapes").jsonObject.getValue("PinEntry").jsonObject
        assertEquals(setOf("target", "ask"), listed.keys)
        assertEquals("string or lock_screen", listed.string("target"))
        assertEquals("boolean", listed.string("ask"))
    }

    @Test fun discoveryCallbackAndAuditNamesArePinned() {
        val discovery = file.getValue("discovery").jsonObject
        assertEquals(ModuleProtocol.DISCOVERY_ACTION, discovery.string("action"))
        assertEquals(ModuleProtocol.BIND_PERMISSION, discovery.string("permission"))
        assertEquals(ModuleProtocol.DECLARATION_METADATA, discovery.string("metaData"))
        assertEquals(ModuleProtocol.CALLBACK_DESCRIPTOR, file.getValue("callback").jsonObject.string("descriptor"))
        assertEquals(
            mapOf("on" to AuditAction.MODULE_ON.key, "off" to AuditAction.MODULE_OFF.key, "blocked" to AuditAction.MODULE_BLOCKED.key),
            file.getValue("audit").jsonObject.mapValues { (_, action) -> action.jsonPrimitive.content },
        )
    }

    @Test fun declarationFieldsAndLimitsMatchTheContract() {
        val keys = listOf(Field.VERSION, Field.ID, Field.INTERFACES, Field.ABILITIES)
        assertEquals(keys.map(Field::key), schema.strings("required"))
        assertEquals((keys + Field.REQUIRES + Field.SLOT + Field.SWITCHES + Field.GRANTS + Field.SETTINGS_ACTIVITY + Field.GUIDES).map(Field::key).toSet(), fields.keys)
        assertEquals("object", schema.string("type"))
        assertEquals(true, schema.getValue("additionalProperties").jsonPrimitive.boolean)
        assertEquals(Limits.MAX_BYTES, declaration.number("maxBytes"))
        assertEquals(Limits.MAX_DEPTH, declaration.number("maxDepth"))
        assertField(fields, Field.VERSION, "integer", "const", Limits.VERSION)
        assertEquals("decimal-integer", fields.getValue(Field.VERSION.key).jsonObject.string("x-jsonToken"))
        assertField(fields, Field.ID, "string", "maxLength", Limits.MAX_ID_CHARS, Limits.moduleIdPattern.pattern)
        assertField(fields, Field.INTERFACES, "array", "maxItems", Limits.MAX_INTERFACES)
        assertField(fields, Field.ABILITIES, "array", "maxItems", Limits.MAX_ABILITIES)
        assertField(fields, Field.SWITCHES, "array", "maxItems", DeclaredSettings.MAX_SETTINGS)
        assertField(fields, Field.GRANTS, "array", "maxItems", DeclaredSettings.MAX_SETTINGS)
        assertField(fields, Field.SETTINGS_ACTIVITY, "string", "maxLength", DeclaredSettings.MAX_ACTIVITY)
        val grant = fields.getValue(Field.GRANTS.key).jsonObject.getValue("items").jsonObject
        assertField(grant.getValue("properties").jsonObject, Field.CHOICES, "array", "maxItems", DeclaredSettings.MAX_CHOICES)
        val allowedInterfaces = fields.getValue(Field.INTERFACES.key).jsonObject
        assertEquals(1, allowedInterfaces.number("minItems"))
        assertEquals(true, allowedInterfaces.getValue("uniqueItems").jsonPrimitive.boolean)
        val interfaceSchema = allowedInterfaces.getValue("items").jsonObject
        assertEquals("string", interfaceSchema.string("type"))
        assertEquals(Limits.MAX_INTERFACE_KEY_CHARS, interfaceSchema.number("maxLength"))
        assertEquals(Limits.interfacePattern.pattern, interfaceSchema.string("pattern"))
        assertEquals(Limits.MAX_INTERFACE_MAJOR, interfaceSchema.number("x-maxMajor"))
        val requires = fields.getValue(Field.REQUIRES.key).jsonObject
        assertEquals("array", requires.string("type"))
        assertEquals(Limits.MAX_REQUIRES, requires.number("maxItems"))
        assertEquals(true, requires.getValue("uniqueItems").jsonPrimitive.boolean)
        assertEquals(interfaceSchema, requires.getValue("items").jsonObject)
        val slot = fields.getValue(Field.SLOT.key).jsonObject
        assertEquals("string", slot.string("type"))
        assertEquals(SandboxSlot.entries.map { it.key }, slot.strings("enum"))
        assertEquals(ModuleInterface.Standard.CODE.version.key, slot.string("x-requiresInterface"))
    }

    @Test fun abilityFieldsTiersAndLimitsMatchTheContract() {
        val array = fields.getValue(Field.ABILITIES.key).jsonObject
        val ability = array.getValue("items").jsonObject
        assertEquals(Field.ID.key, array.string("x-uniqueBy"))
        assertEquals("object", ability.string("type"))
        assertEquals(true, ability.getValue("additionalProperties").jsonPrimitive.boolean)
        val names = listOf(Field.ID, Field.TITLE, Field.DESCRIPTION, Field.INTERFACE, Field.TIER).map(Field::key)
        assertEquals(names, ability.strings("required"))
        val properties = ability.getValue("properties").jsonObject
        assertEquals(names.toSet(), properties.keys)
        assertField(properties, Field.ID, "string", "maxLength", Limits.MAX_ABILITY_ID_CHARS, Limits.abilityIdPattern.pattern)
        assertField(properties, Field.TITLE, "string", "maxLength", Limits.MAX_TITLE_CODE_POINTS, Limits.displayTextPattern.pattern)
        assertField(properties, Field.DESCRIPTION, "string", "maxLength", Limits.MAX_DESCRIPTION_CODE_POINTS, Limits.displayTextPattern.pattern)
        for (field in listOf(Field.TITLE, Field.DESCRIPTION)) {
            assertEquals(true, properties.getValue(field.key).jsonObject.getValue("x-nonBlank").jsonPrimitive.boolean)
        }
        assertField(properties, Field.INTERFACE, "string", "maxLength", Limits.MAX_INTERFACE_KEY_CHARS)
        assertEquals(Field.INTERFACES.key, properties.getValue(Field.INTERFACE.key).jsonObject.string("x-reference"))
        val tier = properties.getValue(Field.TIER.key).jsonObject
        assertEquals("string", tier.string("type"))
        assertEquals(ModuleAbility.Tier.entries.map { it.key }, tier.strings("enum"))
    }

    @Test fun everyStandardInterfaceHasThePinnedKeyMajorAndDescriptor() {
        assertEquals(ModuleInterface.Standard.entries.map { it.version.key }.toSet(), interfaces.keys)
        for (standard in ModuleInterface.Standard.entries) {
            val pinned = interfaces.getValue(standard.version.key).jsonObject
            assertEquals(standard.nameOnWire, pinned.string("name"))
            assertEquals(standard.major, pinned.number("major"))
            assertEquals(standard.descriptor, pinned.string("descriptor"))
        }
    }

    @Test fun screenFactsMatchThePinnedLimitsAndFields() {
        val screen = interfaces.getValue(ModuleInterface.Standard.SCREEN.version.key).jsonObject
        val limits = screen.getValue("limits").jsonObject
        val shapes = screen.getValue("shapes").jsonObject
        val node = shapes.getValue("Node").jsonObject
        val window = shapes.getValue("Window").jsonObject
        assertEquals(ScreenLimits.NODE_CLASS_MAX_CODE_POINTS, limits.number("nodeClassMaxCodePoints"))
        assertEquals(ScreenLimits.WINDOW_MAX_LOCALES, limits.number("windowMaxLocales"))
        assertEquals(ScreenLimits.WINDOW_MAX_TEXTS, limits.number("windowMaxTexts"))
        assertEquals(ScreenLimits.WINDOW_TEXT_MAX_CODE_POINTS, limits.number("windowTextMaxCodePoints"))
        assertEquals("string?", node.string("class"))
        assertEquals("string?", node.string("hint"))
        assertEquals("integer or null?", node.string("labelFor"))
        assertEquals("Field[]?", window.string("fields"))
        assertEquals("Window[]", shapes.getValue("Snapshot").jsonObject.string("windows"))
        val calls = screen.getValue("calls").jsonObject
        assertEquals(ScreenCall.entries.map(ScreenCall<*, *>::key).toSet(), calls.keys)
        val prepare = calls.getValue("prepare_pin").jsonObject
        assertEquals(setOf("package", "field", "keys"), prepare.getValue("request").jsonObject.keys)
        assertTrue(prepare.getValue("reply").jsonObject.isEmpty())
        val snapshot = calls.getValue("snapshot").jsonObject
        assertEquals("boolean?", snapshot.getValue("request").jsonObject.string("keyboard"))
        val type = calls.getValue("type").jsonObject
        assertEquals("boolean?", type.getValue("request").jsonObject.string("secret"))
        assertEquals(emptySet(), type.getValue("reply").jsonObject.keys)
        val shot = calls.getValue("screenshot").jsonObject
        assertEquals("Window[]", shot.getValue("reply").jsonObject.string("windows"))
        assertEquals(
            NodeFlag.entries.map { Json.encodeToJsonElement(NodeFlag.serializer(), it).jsonPrimitive.content },
            shapes.strings("NodeFlag"),
        )
        assertEquals(
            WindowType.entries.map { Json.encodeToJsonElement(WindowType.serializer(), it).jsonPrimitive.content },
            shapes.strings("WindowType"),
        )
        assertEquals(setOf("version", "avoidList"), calls.getValue("setup_status").jsonObject.getValue("reply").jsonObject.keys)
        assertEquals(
            AvoidList.entries.map { Json.encodeToJsonElement(AvoidList.serializer(), it).jsonPrimitive.content },
            shapes.strings("AvoidList"),
        )
    }

    @Test fun pinEntryHasItsOwnDescriptorAndNoScreenCalls() {
        val pin = interfaces.getValue(ModuleInterface.Standard.SCREEN_PIN.version.key).jsonObject
        assertEquals("app.receptor.IPinModule", pin.string("descriptor"))
        assertFalse(ScreenCall.entries.any { it.key in pin.getValue("calls").jsonObject.keys })
    }

    @Test fun noCallUsesAReservedCode() {
        val codes = mapOf(
            ModuleInterface.Standard.SCREEN to ScreenCall.entries.map { it.code },
            ModuleInterface.Standard.SCREEN_PIN to PinCall.entries.map { it.code },
        )
        for ((standard, used) in codes) {
            val reserved = interfaces.getValue(standard.version.key).jsonObject.getValue("reservedCodes").jsonArray.map { it.jsonPrimitive.int }
            assertTrue(reserved.isNotEmpty())
            assertEquals(emptyList(), reserved.filter { it in used }, standard.version.key)
        }
    }

    @Test fun screenTransactionsMatchThePinnedTransport() {
        val transport = file.getValue("transport").jsonObject
        assertEquals(ModuleProtocol.ACCEPTED, transport.number("accepted"))
        assertEquals(ModuleProtocol.REFUSED, transport.number("refused"))
        assertEquals(ModuleProtocol.BIND_TIMEOUT_MS.toInt(), transport.number("bindTimeoutMs"))
        assertEquals(ModuleProtocol.CALL_TIMEOUT_MS.toInt(), transport.number("callTimeoutMs"))
        assertEquals(ModuleProtocol.REQUEST_MAX_BYTES, transport.number("requestMaxBytes"))
        assertEquals(ModuleProtocol.REPLY_MAX_BYTES, transport.number("replyMaxBytes"))
        assertEquals(ModuleProtocol.EVENT_MAX_BYTES, transport.number("eventMaxBytes"))
        assertEquals(ModuleProtocol.EVENT_MAX_PER_SECOND, transport.number("eventMaxPerSecond"))
        val events = file.getValue("callback").jsonObject.getValue("events").jsonObject
        assertEquals(ScreenEvent.FRONT_CHANGED.code, events.getValue("front_changed").jsonObject.number("code"))
        assertEquals(ScreenEvent.ACTING_STOPPED.code, events.getValue("acting_stopped").jsonObject.number("code"))
        for (call in ScreenCall.entries) {
            val interfaceSpec = interfaces.getValue(call.targetInterface.version.key).jsonObject
            val spec = interfaceSpec.getValue("calls").jsonObject.getValue(call.key).jsonObject
            assertEquals(call.code, spec.number("code"))
            assertEquals(call.tier.key, spec.string("tier"))
            assertEquals(call.maxTimeoutMs.toInt(), spec["timeoutMs"]?.jsonPrimitive?.int ?: transport.number("callTimeoutMs"))
            assertEquals(call.takesPendingIntent, spec["takesPendingIntent"]?.jsonPrimitive?.boolean ?: false)
            assertEquals(call.callback != null, spec["takesBinder"]?.jsonPrimitive?.boolean ?: false)
            assertEquals(call.repliesFd, spec["repliesFd"]?.jsonPrimitive?.boolean ?: false)
        }
    }

    @Test fun codeBuildsOnTheExistingSlotAndAttachProtocols() {
        val code = interfaces.getValue(ModuleInterface.Standard.CODE.version.key).jsonObject
        assertEquals("sandboxes.json#/binder", code.string("sandboxProtocol"))
        val calls = code.getValue("calls").jsonObject
        assertEquals(SandboxCall.entries.map { it.key }.toSet(), calls.keys)
        for (call in SandboxCall.entries) {
            assertEquals(call.key, calls.getValue(call.key).jsonObject.string("sandboxCall"))
        }
        val limits = code.getValue("limits").jsonObject
        assertEquals(SandboxLaunch.MAX_TIMEOUT_MS.toInt(), limits.number("runMaxTimeoutMs"))
        assertEquals(SandboxTrigger.MAX_EVENT_CHARS, limits.number("triggerEventMaxChars"))
        val attach = code.getValue("attach").jsonObject
        assertEquals(Wire.ATTACH_DESCRIPTOR, attach.string("descriptor"))
        assertEquals(CodeAttach.DESCRIPTOR, attach.string("descriptor"))
        val open = attach.getValue("calls").jsonObject.getValue("open_command").jsonObject
        assertEquals(CodeAttach.OPEN_COMMAND_CODE, open.number("code"))
        assertEquals(true, open.getValue("takesFd").jsonPrimitive.boolean)
        assertEquals(CodeAttach.ACCEPTED, open.number("accepted"))
        assertEquals(CodeAttach.REFUSED, open.number("refused"))
        val hello = open.getValue("hello").jsonObject
        assertEquals(Wire.VERSION, hello.number("v"))
        assertEquals(Wire.OP_COMMAND, hello.string("op"))
        assertEquals(CodeCommandHello.serializer().descriptor.elementNames.toSet(), hello.keys)
        assertEquals(setOf("v", "op", "argv", "cwd"), hello.keys)
        assertTrue(CodeCommandHello.CALLER_IDENTITY_FIELDS.none { it in hello.keys })
    }

    @Test fun codeLimitsAreTheOnesTheSlotApplies() {
        val limits = interfaces.getValue(ModuleInterface.Standard.CODE.version.key).jsonObject.getValue("limits").jsonObject
        assertEquals(
            mapOf(
                "requestMaxBytes" to CodeSandboxLimits.REQUEST_MAX_BYTES.toLong(),
                "runMaxTimeoutMs" to SandboxLaunch.MAX_TIMEOUT_MS,
                "runFrameMaxBytes" to CodeSandboxLimits.RUN_FRAME_MAX_BYTES.toLong(),
                "triggerEventMaxChars" to SandboxTrigger.MAX_EVENT_CHARS.toLong(),
                "viewMaxBytes" to CodeSandboxLimits.VIEW_MAX_BYTES.toLong(),
                "viewTextMaxBytes" to CodeSandboxLimits.VIEW_TEXT_MAX_BYTES.toLong(),
                "fileIdleTimeoutMs" to CodeSandboxLimits.FILE_IDLE_TIMEOUT_MS,
                "fileDeadlineMs" to CodeSandboxLimits.FILE_DEADLINE_MS,
            ),
            limits.mapValues { it.value.jsonPrimitive.content.toLong() },
        )
    }

    @Test fun theCodeRunRequestHasTheContractsFieldsAndNoCallGrant() {
        val code = interfaces.getValue(ModuleInterface.Standard.CODE.version.key).jsonObject
        val run = code.getValue("calls").jsonObject.getValue("run").jsonObject
        assertEquals(CodeRunRequest.serializer().descriptor.elementNames.toSet(), run.getValue("request").jsonObject.keys)
        assertFalse(CodeRunRequest.CALL_GRANT_FIELD in run.getValue("request").jsonObject.keys)
        assertEquals(setOf("cmd", "cwd", "timeoutMs", "background", "trigger", "usesEgressProxy"), run.getValue("request").jsonObject.keys)
    }

    @Test fun codeServesTheSandboxProtocolFromItsOwnModuleService() {
        val code = interfaces.getValue(ModuleInterface.Standard.CODE.version.key).jsonObject
        assertEquals(SandboxBinder.MODULE_SERVICE, code.string("service"))
        assertEquals(ProtocolFiles.getObject("sandboxes.json").getValue("binder").jsonObject.string("descriptor"), code.string("descriptor"))
        val appended = code.getValue("calls").jsonObject.filterValues { it.jsonObject["appendBinder"] != null }.keys
        assertEquals(setOf(SandboxCall.RUN.key), appended)
        assertEquals("attach", code.getValue("calls").jsonObject.getValue("run").jsonObject.string("appendBinder"))
        assertEquals(appended, SandboxCall.entries.filter(SandboxCallRules::takesAttach).map { it.key }.toSet())
    }

    @Test fun codeRefusalsForATransactionAndABindingHaveTheirOwnNames() {
        val refusals = file.getValue("refusals").jsonObject.keys
        assertEquals(setOf(SandboxReply.Failed.key, SandboxReply.Unavailable.key), setOf("failed", "unavailable").intersect(refusals))
    }

    @Test fun refusalExitsMatchTheExistingExitContract() {
        val exits = ProtocolFiles.getObject("exit-codes.json")
        val existing = ProtocolFiles.getObject("refusals.json")
        file.getValue("refusals").jsonObject.forEach { (reason, mapping) ->
            val exit = mapping.jsonObject.string("exit")
            exits.getValue(exit)
            assertEquals(exits.getValue(exit).jsonPrimitive.int, ScreenRefusal.entries.single { it.key == reason }.exit)
            existing[reason]?.let { assertEquals(it.jsonObject.string("exit"), exit) }
        }
    }

    private fun assertField(fields: JsonObject, field: Field, type: String, limit: String, number: Int, pattern: String? = null) {
        val spec = fields.getValue(field.key).jsonObject
        assertEquals(type, spec.string("type"))
        assertEquals(number, spec.number(limit))
        pattern?.let { assertEquals(it, spec.string("pattern")) }
    }
}

internal fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content
internal fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.int
internal fun JsonObject.strings(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content }
