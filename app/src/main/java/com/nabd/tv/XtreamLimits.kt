package com.nabd.tv

/**
 * Conservative limits for untrusted Xtream provider responses.
 *
 * The HTTP body is bounded before JSON parsing; collection and generated-output
 * limits then prevent a valid-but-hostile response from expanding without bound.
 */
internal object XtreamLimits {
    const val MAX_RESPONSE_BYTES = 16L * 1024 * 1024
    const val MAX_CATEGORY_RESPONSE_BYTES = 4L * 1024 * 1024
    const val MAX_EPISODE_RESPONSE_BYTES = 8L * 1024 * 1024

    const val MAX_CATEGORY_COUNT = 10_000
    const val MAX_ITEM_COUNT = 50_000
    const val MAX_SEASON_COUNT = 200
    const val MAX_EPISODE_COUNT = 20_000

    const val MAX_ID_CHARS = 128
    const val MAX_NAME_CHARS = 512
    const val MAX_FIELD_CHARS = 2_048
    const val MAX_URL_CHARS = 8 * 1024
    const val MAX_GENERATED_M3U_CHARS = 64 * 1024 * 1024

    const val MAX_PROVIDER_BASE_CHARS = 2_048
    const val MAX_CREDENTIAL_CHARS = 256

    private val safeId = Regex("[A-Za-z0-9_-]{1,128}")
    private val safeExtension = Regex("[A-Za-z0-9]{1,12}")

    internal fun isSafeProviderBase(value: String): Boolean {
        if (value.length !in 1..MAX_PROVIDER_BASE_CHARS ||
            !(value.startsWith("http://", ignoreCase = true) || value.startsWith("https://", ignoreCase = true)) ||
            value.any { it.isWhitespace() || Character.isISOControl(it) } ||
            value.contains('?') || value.contains('#') || value.contains('\\')
        ) return false
        val authority = value.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
        return authority.isNotBlank()
    }

    internal fun isSafeCredential(value: String): Boolean =
        value.length in 1..MAX_CREDENTIAL_CHARS && value.none { Character.isISOControl(it) }

    internal fun sanitizeAttribute(value: String, maxChars: Int = MAX_FIELD_CHARS): String {
        val limited = value.take(maxChars.coerceAtLeast(0))
        return buildString(limited.length) {
            limited.forEach { ch ->
                append(when {
                    ch == '"' -> '\''
                    Character.isISOControl(ch) -> ' '
                    else -> ch
                })
            }
        }
    }

    /**
     * A user name or password as one URL path segment. Only the characters that would break the path are escaped
     * ('%' first, then '/', '?', '#', '\\', spaces and control characters). Every login that already worked keeps exactly
     * the same stream URLs, so favourites, watch history and resume points (all keyed by URL) are not lost.
     */
    internal fun pathSegment(value: String): String = buildString(value.length) {
        value.forEach { ch ->
            when {
                ch == '%' -> append("%25")
                ch == '/' -> append("%2F")
                ch == '?' -> append("%3F")
                ch == '#' -> append("%23")
                ch == '\\' -> append("%5C")
                ch == ' ' -> append("%20")
                Character.isISOControl(ch) || ch.isWhitespace() -> ch.toString().toByteArray(Charsets.UTF_8).forEach { b -> append('%').append("%02X".format(b)) }
                else -> append(ch)
            }
        }
    }

    internal fun isSafeId(value: String): Boolean = safeId.matches(value)

    internal fun safeExtension(value: String): String =
        value.takeIf { safeExtension.matches(it) } ?: "mp4"

    /** Appends one complete M3U record or rejects the whole record without partial output. */
    internal fun appendRecord(target: StringBuilder, record: String, maxChars: Int = MAX_GENERATED_M3U_CHARS) {
        require(maxChars >= 0 && target.length <= maxChars && record.length <= maxChars - target.length) {
            "Generated Xtream playlist exceeds the configured size limit"
        }
        target.append(record)
    }
}
