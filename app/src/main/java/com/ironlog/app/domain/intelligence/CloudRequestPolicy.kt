package com.ironlog.app.domain.intelligence

/** Explicit request capabilities; compatibility retries only address named parameter errors. */
internal data class CloudRequestOptions(
    val completionTokenLimit: Boolean,
    val includeTemperature: Boolean,
    val jsonMode: Boolean,
)

internal object CloudRequestPolicy {
    fun initial(model: String, jsonMode: Boolean): CloudRequestOptions {
        val id = model.substringAfterLast('/').lowercase()
        val reasoning = Regex("^(o[134](?:[-.].*)?|gpt-5(?:[-.].*)?)$").matches(id)
        return CloudRequestOptions(reasoning, !reasoning, jsonMode)
    }

    fun retry(status: Int, errorBody: String, current: CloudRequestOptions): CloudRequestOptions? {
        if (status !in setOf(400, 422)) return null
        val body = errorBody.lowercase()
        if (listOf("unsupported", "not supported", "not allowed", "unknown parameter", "unrecognized").none { it in body }) return null
        val adjusted = when {
            "max_tokens" in body && !current.completionTokenLimit -> current.copy(completionTokenLimit = true)
            "temperature" in body && current.includeTemperature -> current.copy(includeTemperature = false)
            "response_format" in body && current.jsonMode -> current.copy(jsonMode = false)
            else -> return null
        }
        return adjusted.takeUnless { it == current }
    }
}
