package com.mcas.server.typegen

import com.mcas.core.Rules
import com.mcas.core.api.API_VERSION
import com.mcas.core.api.Access
import com.mcas.core.api.Body
import com.mcas.core.api.Endpoint
import com.mcas.core.api.Endpoints
import com.mcas.core.api.ErrorCodes
import com.mcas.core.api.ErrorDto
import com.mcas.core.api.Method
import com.mcas.core.api.ParamType
import com.mcas.core.api.QueryParam
import com.mcas.server.analysis.StandTestEvaluator
import com.mcas.server.api.AttachmentService
import com.mcas.server.api.ChallengeService
import com.mcas.server.api.LabService
import com.mcas.server.api.ProfileService
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.descriptors.PolymorphicKind
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * The REST API as an OpenAPI 3.1 document, generated from the endpoint descriptions in `core` and the
 * serializers of the DTOs – the same sources the routes and the TypeScript types come from.
 */
@OptIn(ExperimentalSerializationApi::class)
object OpenApiGenerator {
    private val pretty = Json {
        prettyPrint = true
        prettyPrintIndent = "  "
    }

    /** Allowed values of string fields, by `Type.field`. */
    private val enums: Map<String, Collection<String>> = buildMap {
        fun both(type: String, field: String, values: Collection<String>) {
            put("${type}Input.$field", values)
            put("${type}Dto.$field", values)
        }
        both("Meal", "size", Rules.MEAL_SIZES)
        both("Meal", "preparation", Rules.MEAL_PREPARATIONS)
        both("Food", "category", Rules.FOOD_CATEGORIES)
        both("Food", "tolerance", Rules.TOLERANCES)
        both("Tag", "category", Rules.TAG_CATEGORIES)
        both("MedicationDef", "kind", Rules.MEDICATION_KINDS)
        both("SymptomDef", "organSystem", Rules.ORGAN_SYSTEMS)
        both("Vital", "position", Rules.VITAL_POSITIONS)
        both("Challenge", "status", ChallengeService.STATUSES)
        both("Challenge", "verdict", ChallengeService.VERDICTS)
        put("ChallengeStepDto.outcome", ChallengeService.OUTCOMES)
        both("LabTest", "category", LabService.CATEGORIES)
        both("LabTest", "specimen", LabService.SPECIMENS)
        both("LabResult", "context", LabService.CONTEXTS)
        both("LabResult", "comparator", LabService.COMPARATORS)
        both("Attachment", "kind", AttachmentService.KINDS)
        both("Attachment", "docType", AttachmentService.DOC_TYPES)
        both("StandTest", "protocol", StandTestEvaluator.PROTOCOLS)
        both("StandTest", "mode", StandTestEvaluator.MODES)
        both("StandTest", "status", StandTestEvaluator.STATUSES)
        both("StandTest", "abortReason", StandTestEvaluator.ABORT_REASONS)
        put("StandTestReadingDto.phase", StandTestEvaluator.PHASES)
        both("Profile", "bloodType", ProfileService.BLOOD_TYPES)
        put("ProfileDiagnosisDto.status", ProfileService.DIAGNOSIS_STATUSES)
        put("ProfileIntoleranceDto.kind", ProfileService.INTOLERANCE_KINDS)
    }

    /** Ranges of number fields, by `Type.field`. */
    private val ranges: Map<String, Pair<Number, Number>> = buildMap {
        fun range(key: String, limits: LongRange) = put(key, limits.first to limits.last)
        fun range(key: String, limits: ClosedFloatingPointRange<Double>) = put(key, limits.start to limits.endInclusive)
        range("DrinkInput.volumeMl", Rules.DRINK_VOLUME_ML)
        range("ContainerInput.volumeMl", Rules.CONTAINER_VOLUME_ML)
        range("NightEntryInput.drinkVolumeMl", Rules.NIGHT_DRINK_VOLUME_ML)
        range("MedicationEntryInput.dose", Rules.DOSE)
        range("FoodInput.histamineLevel", Rules.HISTAMINE_LEVEL)
        range("SymptomEntryInput.severity", Rules.SYMPTOM_SEVERITY)
        range("SymptomEntryInput.durationMin", Rules.SYMPTOM_DURATION_MIN)
        range("EpisodeInput.grade", Rules.EPISODE_GRADE)
        range("VitalInput.heartRate", Rules.HEART_RATE)
        range("VitalInput.systolic", Rules.SYSTOLIC)
        range("VitalInput.diastolic", Rules.DIASTOLIC)
        range("VitalInput.spo2", Rules.SPO2)
    }

    /** The document served at `/api/openapi.json`. */
    val document: JsonObject by lazy { generate() }

    fun generateJson(endpoints: List<Endpoint<*, *>> = Endpoints.all): String = pretty.encodeToString(JsonObject.serializer(), generate(endpoints)) + "\n"

    fun generate(endpoints: List<Endpoint<*, *>> = Endpoints.all): JsonObject {
        val schemas = sortedMapOf<String, JsonElement>()
        fun ref(descriptor: SerialDescriptor): JsonObject = schemaOf(descriptor, schemas)
        ref(ErrorDto.serializer().descriptor)

        val paths = LinkedHashMap<String, MutableMap<String, JsonObject>>()
        for (endpoint in endpoints) {
            paths.getOrPut(endpoint.path) { LinkedHashMap() }[endpoint.method.name.lowercase()] = operation(endpoint, ::ref)
        }

        return buildJsonObject {
            put("openapi", "3.1.0")
            putJsonObject("info") {
                put("title", "MCAS Tracker Server API")
                put("version", API_VERSION.toString())
                put("description", DESCRIPTION)
                putJsonObject("license") {
                    put("name", "AGPL-3.0-only")
                    put("identifier", "AGPL-3.0-only")
                }
            }
            putJsonArray("servers") { addJsonObject { put("url", "/") } }
            putJsonArray("tags") { endpoints.map { it.tag }.distinct().forEach { tag -> addJsonObject { put("name", tag) } } }
            putJsonArray("security") {
                addJsonObject { putJsonArray("session") {} }
                addJsonObject { putJsonArray("device") {} }
            }
            putJsonObject("paths") {
                for ((path, operations) in paths) {
                    putJsonObject(path) { operations.forEach { (method, operation) -> put(method, operation) } }
                }
            }
            putJsonObject("components") {
                putJsonObject("securitySchemes") {
                    putJsonObject("session") {
                        put("type", "apiKey")
                        put("in", "cookie")
                        put("name", "mcas_session")
                        put("description", "Session of the web app (login or setup)")
                    }
                    putJsonObject("device") {
                        put("type", "http")
                        put("scheme", "bearer")
                        put("description", "Device token from pairing (`mcas_…`), valid until the device is disconnected")
                    }
                }
                putJsonObject("parameters") {
                    putJsonObject("csrf") {
                        put("name", "X-Requested-With")
                        put("in", "header")
                        put("required", true)
                        put("description", "Required on every request that changes something")
                        putJsonObject("schema") { put("const", "mcas") }
                    }
                }
                putJsonObject("responses") {
                    putJsonObject("Error") {
                        put("description", "Error with a stable code in `error`")
                        putJsonObject("content") {
                            putJsonObject("application/json") {
                                putJsonObject("schema") { put("\$ref", "#/components/schemas/ErrorDto") }
                            }
                        }
                    }
                }
                putJsonObject("schemas") { schemas.forEach { (name, schema) -> put(name, schema) } }
            }
        }
    }

    private fun operation(endpoint: Endpoint<*, *>, ref: (SerialDescriptor) -> JsonObject): JsonObject = buildJsonObject {
        put("operationId", operationId(endpoint))
        put("summary", endpoint.summary)
        putJsonArray("tags") { add(endpoint.tag) }
        when (endpoint.access) {
            Access.PUBLIC -> putJsonArray("security") {}
            Access.SESSION -> putJsonArray("security") { addJsonObject { putJsonArray("session") {} } }
            Access.DEVICE -> putJsonArray("security") { addJsonObject { putJsonArray("device") {} } }
            Access.USER -> Unit
        }
        val parameters = buildJsonArray {
            for (name in endpoint.pathParams) {
                addJsonObject {
                    put("name", name)
                    put("in", "path")
                    put("required", true)
                    putJsonObject("schema") {
                        put("type", "string")
                        if (name == "date") put("format", "date")
                    }
                }
            }
            for (param in endpoint.query) add(queryParameter(param))
            if (endpoint.method != Method.GET) addJsonObject { put("\$ref", "#/components/parameters/csrf") }
        }
        if (parameters.isNotEmpty()) put("parameters", parameters)
        when (val request = endpoint.request) {
            is Body.Json -> putJsonObject("requestBody") {
                put("required", true)
                putJsonObject("content") { putJsonObject("application/json") { put("schema", ref(request.serializer.descriptor)) } }
            }
            is Body.Raw -> putJsonObject("requestBody") {
                put("required", true)
                putJsonObject("content") { putJsonObject(request.contentType) { put("schema", BINARY) } }
            }
            Body.None -> Unit
        }
        putJsonObject("responses") {
            putJsonObject(endpoint.status.toString()) {
                put("description", STATUS_TEXT.getValue(endpoint.status))
                when (val response = endpoint.response) {
                    is Body.Json -> putJsonObject("content") {
                        putJsonObject("application/json") { put("schema", ref(response.serializer.descriptor)) }
                    }
                    is Body.Raw -> putJsonObject("content") { putJsonObject(response.contentType) { put("schema", BINARY) } }
                    Body.None -> Unit
                }
            }
            putJsonObject("default") { put("\$ref", "#/components/responses/Error") }
        }
        if (endpoint.errors.isNotEmpty()) {
            putJsonArray("x-error-codes") { endpoint.errors.distinct().forEach { add(it) } }
        }
    }

    private fun queryParameter(param: QueryParam): JsonObject = buildJsonObject {
        put("name", param.name)
        put("in", "query")
        put("required", param.required)
        if (param.description.isNotEmpty()) put("description", param.description)
        putJsonObject("schema") {
            when (param.type) {
                ParamType.STRING -> put("type", "string")
                ParamType.INT -> { put("type", "integer"); put("format", "int32") }
                ParamType.LONG -> { put("type", "integer"); put("format", "int64") }
                ParamType.BOOLEAN -> put("type", "boolean")
                ParamType.DATE -> { put("type", "string"); put("format", "date") }
            }
            if (param.allowed.isNotEmpty()) putJsonArray("enum") { param.allowed.forEach { add(it) } }
        }
    }

    /** `POST /api/drinks` → `postDrinks`, `PUT /api/drinks/{id}` → `putDrinksById`. */
    private fun operationId(endpoint: Endpoint<*, *>): String {
        val words = endpoint.path.removePrefix("/api/").split('/', '-', '.').filter { it.isNotEmpty() }.flatMap { segment ->
            if (segment.startsWith("{")) listOf("by", segment.trim('{', '}')) else listOf(segment)
        }
        return endpoint.method.name.lowercase() + words.joinToString("") { it.replaceFirstChar(Char::uppercaseChar) }
    }

    private fun schemaOf(descriptor: SerialDescriptor, schemas: MutableMap<String, JsonElement>): JsonObject {
        val name = descriptor.serialName.removeSuffix("?")
        val base: JsonObject = when {
            name == "kotlinx.serialization.json.JsonObject" -> buildJsonObject { put("type", "object") }
            name.startsWith("kotlinx.serialization.json.") -> JsonObject(emptyMap())
            else -> when (descriptor.kind) {
                PrimitiveKind.STRING, PrimitiveKind.CHAR -> buildJsonObject { put("type", "string") }
                PrimitiveKind.BOOLEAN -> buildJsonObject { put("type", "boolean") }
                PrimitiveKind.INT, PrimitiveKind.SHORT, PrimitiveKind.BYTE -> buildJsonObject { put("type", "integer"); put("format", "int32") }
                PrimitiveKind.LONG -> buildJsonObject { put("type", "integer"); put("format", "int64") }
                PrimitiveKind.FLOAT, PrimitiveKind.DOUBLE -> buildJsonObject { put("type", "number"); put("format", "double") }
                StructureKind.LIST -> buildJsonObject {
                    put("type", "array")
                    put("items", schemaOf(descriptor.getElementDescriptor(0), schemas))
                }
                StructureKind.MAP -> buildJsonObject {
                    put("type", "object")
                    put("additionalProperties", schemaOf(descriptor.getElementDescriptor(1), schemas))
                }
                SerialKind.ENUM -> buildJsonObject {
                    put("type", "string")
                    putJsonArray("enum") { (0 until descriptor.elementsCount).forEach { add(descriptor.getElementName(it)) } }
                }
                StructureKind.CLASS, StructureKind.OBJECT -> {
                    declare(descriptor, schemas)
                    buildJsonObject { put("\$ref", "#/components/schemas/${typeName(descriptor)}") }
                }
                is PolymorphicKind -> JsonObject(emptyMap())
                else -> JsonObject(emptyMap())
            }
        }
        return if (descriptor.isNullable) nullable(base) else base
    }

    private fun declare(descriptor: SerialDescriptor, schemas: MutableMap<String, JsonElement>) {
        val name = typeName(descriptor)
        if (name in schemas) return
        schemas[name] = JsonObject(emptyMap())
        val properties = LinkedHashMap<String, JsonElement>()
        val required = mutableListOf<String>()
        for (i in 0 until descriptor.elementsCount) {
            val field = descriptor.getElementName(i)
            var schema = schemaOf(descriptor.getElementDescriptor(i), schemas)
            enums["$name.$field"]?.let { values -> schema = withConstraint(schema) { putJsonArray("enum") { values.forEach { add(it) } } } }
            ranges["$name.$field"]?.let { (min, max) ->
                schema = withConstraint(schema) {
                    put("minimum", min)
                    put("maximum", max)
                }
            }
            properties[field] = schema
            if (!descriptor.isElementOptional(i)) required += field
        }
        schemas[name] = buildJsonObject {
            put("type", "object")
            put("properties", JsonObject(properties))
            if (required.isNotEmpty()) putJsonArray("required") { required.forEach { add(it) } }
        }
    }

    /** Adds a constraint to a plain schema; a nullable one keeps `null` allowed (an enum then also lists null). */
    private fun withConstraint(schema: JsonObject, constraint: JsonObjectBuilder.() -> Unit): JsonObject {
        val added = buildJsonObject(constraint)
        val nullableEnum = added["enum"] != null && (schema["type"] as? JsonArray)?.contains(JsonPrimitive("null")) == true
        return JsonObject(
            schema + added + if (nullableEnum) mapOf("enum" to JsonArray((added["enum"] as JsonArray) + JsonPrimitive(null as String?))) else emptyMap(),
        )
    }

    private fun nullable(schema: JsonObject): JsonObject {
        val type = schema["type"]
        return when {
            type is JsonPrimitive -> JsonObject(schema + ("type" to buildJsonArray { add(type); add("null") }))
            schema.isEmpty() -> schema
            else -> buildJsonObject {
                putJsonArray("anyOf") {
                    add(schema)
                    addJsonObject { put("type", "null") }
                }
            }
        }
    }

    private fun typeName(descriptor: SerialDescriptor): String = descriptor.serialName.removeSuffix("?").substringAfterLast('.')

    private val BINARY = buildJsonObject {
        put("type", "string")
        put("format", "binary")
    }

    private val STATUS_TEXT = mapOf(200 to "OK", 201 to "Created", 204 to "No content")

    private val DESCRIPTION = """
        |REST API of the self-hosted MCAS Tracker Server – the contract for the web app and the mobile client.
        |
        |- Errors come as `ErrorDto` with a stable code in `error`: ${ErrorCodes.all.joinToString(", ") { "`$it`" }}.
        |- Writes need the header `X-Requested-With: mcas`. Updates and deletes send the `rev` the client last saw as `baseRev`.
        |- Clients may create rows with their own UUID (`id`) and send `X-Mcas-Merge: fields`, so a repeated request or a
        |  stale `baseRev` is merged field by field instead of failing.
        |- Timestamps are epoch milliseconds, dates `YYYY-MM-DD`; responses always contain every field, including nulls.
    """.trimMargin()
}
