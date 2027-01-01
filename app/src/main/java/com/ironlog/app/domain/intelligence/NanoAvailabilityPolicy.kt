package com.ironlog.app.domain.intelligence

/** Unavailable does not imply that this hardware can download or update into support. */
internal object NanoAvailabilityPolicy {
    fun fromError(code: Int, message: String): NanoAvailability = when {
        code == 604 -> NanoAvailability.NEEDS_SYSTEM_UPDATE
        code == 8 || code in 601..605 -> NanoAvailability.UNSUPPORTED
        message.contains("downloading", ignoreCase = true) -> NanoAvailability.NEEDS_DOWNLOAD
        else -> NanoAvailability.UNSUPPORTED
    }
}
