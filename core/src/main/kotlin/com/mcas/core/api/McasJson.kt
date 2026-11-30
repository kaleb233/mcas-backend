package com.mcas.core.api

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json

/**
 * The JSON of the API: every key is sent, nulls included (the profile input has no defaults), and unknown keys are
 * ignored so an older client keeps working with a newer server.
 */
@OptIn(ExperimentalSerializationApi::class)
val McasJson: Json = Json {
    encodeDefaults = true
    explicitNulls = true
    ignoreUnknownKeys = true
}
