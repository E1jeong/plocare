package com.senplo.plocare.network

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Keeps purifiers as `plocare-backend` does (`purifiers.service.ts`), for the requests of the settings wizard.
 * [knowsKeys] is false for a server from before the registration key.
 */
internal class FakePurifiers(server: FakeServer, private val catalog: String, private val knowsKeys: Boolean = true) {
    private class Row(val key: String?, var fields: Map<String, JsonElement>)

    private val rows = mutableMapOf<String, Row>()
    private var registered = 0

    /** Every key it was sent, also the repeated ones. */
    val keys = mutableListOf<String?>()
    val ids get() = rows.keys.toList()

    /** The only purifier; fails when there is another one. */
    val single: PurifierResponse get() = json.decodeFromString(JsonObject(rows.values.single().fields).toString())

    /** Another phone finished the setup of this purifier. */
    fun addSensor(id: String) {
        rows.getValue(id).fields += "devices" to json.parseToJsonElement("""[{"id":"d1","mac":"A1B2C3E0EFF4"}]""")
    }

    /** Another phone deleted it. */
    fun remove(id: String) {
        rows -= id
    }

    init {
        server.handler = ::answer
    }

    private fun answer(call: String, body: String): Answer? {
        val method = call.substringBefore(' ')
        val path = call.substringAfter(' ').substringBefore('?')
        if (path == "/v1/catalog/models") return Answer(200, catalog)
        if (path == "/v1/purifiers") {
            return if (method == "GET") {
                Answer(200, JsonArray(rows.values.map { JsonObject(it.fields) }).toString())
            } else {
                Answer(201, create(json.parseToJsonElement(body).jsonObject).toString())
            }
        }
        if (path == "/v1/devices/claims") {
            return Answer(201, """{"claim_id":"c1","claim_token":"claim","expires_at":1}""")
        }
        val id = path.removePrefix("/v1/purifiers/").substringBefore('/')
        val row = rows[id] ?: return Answer(404)
        return when {
            path.endsWith("/usage") -> Answer(200, USAGE)
            path.endsWith("/replacements") -> Answer(200, "[]")
            method == "DELETE" && "if_no_sensor=true" in call && row.fields.getValue("devices").jsonArray.isNotEmpty() ->
                Answer(409, """{"statusCode":409,"error":"Conflict","message":"x","code":"purifier_has_sensor"}""")
            method == "DELETE" -> Answer(204).also { rows -= id }
            method == "PATCH" -> {
                row.fields += json.parseToJsonElement(body).jsonObject - "filters"
                Answer(200, JsonObject(row.fields).toString())
            }
            else -> null
        }
    }

    private fun create(body: JsonObject): JsonObject {
        val key = body["registration_key"]?.jsonPrimitive?.content
        keys += key
        if (knowsKeys && key != null) rows.values.find { it.key == key }?.let { return JsonObject(it.fields) }
        val code = body.getValue("model_code")
        val model = json.parseToJsonElement(catalog).jsonArray.map { it.jsonObject }
            .find { it["model_code"] == code || code in it.getValue("variant_codes").jsonArray }
        val preset = model?.getValue("presets")?.jsonArray?.map { it.jsonObject }
            ?.find { it["management_type"] == body["management_type"] }
        val filters = (body["filters"] ?: preset?.get("filters"))?.jsonArray.orEmpty().mapIndexed { index, filter ->
            JsonObject(
                mapOf("cycle_months" to JsonNull, "rated_capacity_ml" to JsonNull) + filter.jsonObject + mapOf(
                    "id" to JsonPrimitive("f$index"),
                    "baseline_ml" to JsonPrimitive(0),
                    "installed_on" to (body["installed_on"] ?: JsonPrimitive("2026-12-28")),
                ),
            )
        }
        val id = "p${++registered}"
        val nullable = listOf("nickname", "prv_pressure_ckgf_cm2", "household_size", "installed_on").associateWith { JsonNull }
        val fields = nullable + (body - "registration_key") + mapOf(
            "id" to JsonPrimitive(id),
            "catalog_model_id" to (model?.get("id") ?: JsonNull),
            "filtration_type" to (model?.get("filtration_type") ?: JsonNull),
            "filters" to JsonArray(filters),
            "devices" to JsonArray(emptyList()),
            "created_at" to JsonPrimitive(1_797_300_000),
        )
        rows[id] = Row(key, fields)
        return JsonObject(fields)
    }

    private companion object {
        val json: Json = HttpClientFactory.createJson()
        const val USAGE = """{"total_ml":0,"today_ml":0,"daily_avg_ml":0,"recent_daily":[],"last_seen_at":null}"""
    }
}
