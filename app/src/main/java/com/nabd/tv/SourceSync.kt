package com.nabd.tv

import org.json.JSONObject

/** The pure part of the account sync (no Firebase, no Android), so it can be unit-tested. */
object SourceSync {
    /** Everything about a source goes inside the encrypted blob; only the version and the time stay readable. */
    fun toPayload(s: SavedSource): String = JSONObject()
        .put("id", s.id).put("name", s.name).put("kind", s.kind).put("a", s.address)
        .put("user", s.user).put("pass", s.pass).put("icon", s.icon).put("color", s.color).put("t", s.updatedAt)
        .toString()

    fun fromPayload(json: String): SavedSource? = runCatching {
        val o = JSONObject(json)
        val kind = o.getString("kind").takeIf { it == "xtream" || it == "m3u" } ?: return null
        val addr = o.getString("a").takeIf { it.isNotBlank() } ?: return null
        SavedSource(
            o.getString("id"), o.optString("name").ifBlank { addr }, kind, addr, o.optString("user"), o.optString("pass"),
            o.optString("icon"), o.optInt("color", 0).coerceIn(0, SOURCE_DOTS.size - 1), o.optLong("t", 0L)
        )
    }.getOrNull()

    /**
     * Merges the account's copy into this device's list.
     * - a source only the account has is added (unless this device deleted it: [deleted]);
     * - a source both have keeps the most recently changed copy (ties keep the local one);
     * - a newer remote copy with a blank password never wipes a password this device knows.
     * Local order is kept; new sources are appended newest first.
     */
    fun merge(local: List<SavedSource>, remote: List<SavedSource>, deleted: Set<String>): List<SavedSource> {
        val byId = remote.filter { it.id !in deleted }.associateBy { it.id }
        val merged = local.map { l ->
            val r = byId[l.id] ?: return@map l
            if (r.updatedAt > l.updatedAt) r.copy(pass = r.pass.ifEmpty { l.pass }) else l
        }
        val known = local.map { it.id }.toSet()
        return merged + byId.values.filter { it.id !in known }.sortedByDescending { it.updatedAt }
    }
}
