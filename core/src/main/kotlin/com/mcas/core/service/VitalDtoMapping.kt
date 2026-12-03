package com.mcas.core.service

import com.mcas.core.api.McasJson
import com.mcas.core.store.Stored
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import com.mcas.core.api.StandTestDto
import com.mcas.core.api.StandTestReadingDto
import com.mcas.core.api.VitalDto

private fun Stored.str(key: String) = data[key] as String
private fun Stored.strOrNull(key: String) = data[key] as String?
private fun Stored.long(key: String) = (data[key] as Number).toLong()
private fun Stored.intOrNull(key: String) = (data[key] as Number?)?.toInt()

fun Stored.toVitalDto() = VitalDto(
    id = id,
    date = str("date"),
    timestamp = long("timestamp"),
    position = str("position"),
    heartRate = intOrNull("heartRate"),
    systolic = intOrNull("systolic"),
    diastolic = intOrNull("diastolic"),
    spo2 = intOrNull("spo2"),
    comment = strOrNull("comment"),
    rev = rev,
    createdAt = long("createdAt"),
    updatedAt = long("updatedAt"),
)

fun Stored.toStandTestDto() = StandTestDto(
    id = id,
    date = str("date"),
    startTime = long("startTime"),
    protocol = str("protocol"),
    mode = str("mode"),
    status = str("status"),
    abortedAtMinute = intOrNull("abortedAtMinute"),
    abortReason = strOrNull("abortReason"),
    readings = McasJson.decodeFromJsonElement(ListSerializer(StandTestReadingDto.serializer()), data["readings"] as JsonElement),
    comment = strOrNull("comment"),
    rev = rev,
    createdAt = long("createdAt"),
    updatedAt = long("updatedAt"),
)
