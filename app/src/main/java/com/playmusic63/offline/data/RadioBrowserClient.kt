package com.playmusic63.offline.data

import com.playmusic63.offline.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Lightweight zero-dependency client for the community-run Radio Browser API.
 * Completely free, open, ad-free, HTTPS-only, and requires no API key.
 */
object RadioBrowserClient {

    enum class BitrateFilter(
        val key: String,
        val label: String,
        val minKbps: Int?,
        val maxKbps: Int?,
        val preferredKbps: Int?
    ) {
        ALL("all", "All kbps", null, null, null),
        HD_320("320", "320 kbps", 256, 320, 320),
        STD_128("128", "128 kbps", 112, 160, 128),
        LOW_96("low", "Low (~96 kbps)", 32, 96, 96);

        fun matches(bitrateStr: String): Boolean {
            if (this == ALL) return true
            val kbps = parseKbps(bitrateStr) ?: return false
            val minOk = minKbps == null || kbps >= minKbps
            val maxOk = maxKbps == null || kbps <= maxKbps
            return minOk && maxOk
        }

        companion object {
            fun fromKey(key: String?): BitrateFilter =
                values().firstOrNull { it.key == key } ?: ALL

            fun parseKbps(bitrateStr: String): Int? =
                Regex("\\d+").find(bitrateStr)?.value?.toIntOrNull()
        }
    }

    private val mirrors = listOf(
        "https://de1.api.radio-browser.info",
        "https://nl1.api.radio-browser.info",
        "https://at1.api.radio-browser.info",
        "https://all.api.radio-browser.info"
    )

    val QUICK_CATEGORIES: List<Pair<String, String>> = listOf(
        "India" to "country:IN",
        "Top Global" to "top",
        "Favorites" to "favorites",
        "Hindi" to "tag:hindi",
        "Bollywood" to "tag:bollywood",
        "Lo-Fi" to "tag:lofi",
        "Chill" to "tag:chill",
        "Tamil" to "tag:tamil",
        "Telugu" to "tag:telugu",
        "Jazz" to "tag:jazz",
        "Classical" to "tag:classical",
        "Rock" to "tag:rock",
        "Pop" to "tag:pop",
        "Electronic" to "tag:electronic",
        "Ambient" to "tag:ambient",
        "Acoustic" to "tag:acoustic"
    )

    suspend fun fetchCategory(
        spec: String,
        bitrateFilter: BitrateFilter = BitrateFilter.ALL,
        limit: Int = 50
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        val params = mutableListOf(
            "order=votes",
            "reverse=true",
            "hidebroken=true",
            "is_https=true",
            "limit=$limit"
        )
        bitrateFilter.minKbps?.let { params.add("bitrateMin=$it") }
        bitrateFilter.maxKbps?.let { params.add("bitrateMax=$it") }

        when {
            spec.startsWith("country:") -> {
                val code = URLEncoder.encode(spec.removePrefix("country:"), "UTF-8")
                params.add("countrycode=$code")
            }
            spec.startsWith("tag:") -> {
                val tag = URLEncoder.encode(spec.removePrefix("tag:"), "UTF-8")
                params.add("tag=$tag")
            }
            // "top" uses global votes with optional bitrate filter
        }
        val path = "/json/stations/search?${params.joinToString("&")}"
        requestStations(path, bitrateFilter)
    }

    suspend fun searchStations(
        query: String,
        bitrateFilter: BitrateFilter = BitrateFilter.ALL,
        limit: Int = 50
    ): Result<List<Track>> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        val params = mutableListOf(
            "name=$q",
            "order=votes",
            "reverse=true",
            "hidebroken=true",
            "is_https=true",
            "limit=$limit"
        )
        bitrateFilter.minKbps?.let { params.add("bitrateMin=$it") }
        bitrateFilter.maxKbps?.let { params.add("bitrateMax=$it") }
        val path = "/json/stations/search?${params.joinToString("&")}"
        requestStations(path, bitrateFilter)
    }

    private fun requestStations(path: String, bitrateFilter: BitrateFilter): Result<List<Track>> {
        var lastError: Throwable? = null
        for (base in mirrors) {
            try {
                val conn = (URL(base + path).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7000
                    readTimeout = 8000
                    setRequestProperty("User-Agent", "PLAY-Android-OfflineRadio/6.8.0")
                    setRequestProperty("Accept", "application/json")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    lastError = RuntimeException("HTTP $code from $base")
                    conn.disconnect()
                    continue
                }
                val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                conn.disconnect()
                val arr = JSONArray(body)
                val out = mutableListOf<Pair<Int, Track>>()
                val seenUrls = HashSet<String>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val streamUrl = obj.optString("url_resolved").ifBlank { obj.optString("url") }.trim()
                    if (!streamUrl.startsWith("https://", ignoreCase = true) || !seenUrls.add(streamUrl)) continue
                    val name = obj.optString("name").trim()
                    if (name.isBlank()) continue
                    val uuid = obj.optString("stationuuid").ifBlank { streamUrl.hashCode().toString() }
                    val country = obj.optString("country").trim().ifBlank { obj.optString("countrycode").trim() }
                    val tagsRaw = obj.optString("tags").trim()
                    val firstTag = tagsRaw.split(",").map { it.trim() }.firstOrNull { it.isNotEmpty() }
                        ?.replaceFirstChar { it.uppercase() } ?: "Radio"
                    val codec = obj.optString("codec").trim().uppercase().ifBlank { "STREAM" }
                    val bitrate = obj.optInt("bitrate", 0)
                    val bitrateStr = if (bitrate > 0) "$bitrate kbps" else "Live"
                    if (!bitrateFilter.matches(bitrateStr)) continue
                    val favicon = obj.optString("favicon").trim().takeIf { it.startsWith("https://", ignoreCase = true) }

                    out.add(
                        bitrate to Track(
                            id = "radio-$uuid",
                            title = name,
                            artist = country.ifBlank { "Live Radio" },
                            album = "Live Radio · $firstTag",
                            genre = firstTag,
                            mood = firstTag,
                            year = 2026,
                            trackNo = i + 1,
                            durationMs = 0L,
                            uri = streamUrl,
                            artUri = favicon,
                            fallbackArtRes = coverForTag(tagsRaw, i),
                            format = codec,
                            bitrate = bitrateStr,
                            isDemo = false,
                            isLiveStream = true,
                            streamCountry = country,
                            stationUuid = uuid
                        )
                    )
                }

                // Prefer exact target bitrate (e.g., 320 kbps first in HD, 128 in Std, 96 in Low)
                val target = bitrateFilter.preferredKbps
                val sorted = if (target != null) {
                    out.sortedWith(
                        compareBy<Pair<Int, Track>> { if (it.first == target) 0 else 1 }
                            .thenBy { kotlin.math.abs(it.first - target) }
                    ).map { it.second }
                } else {
                    out.map { it.second }
                }
                return Result.success(sorted)
            } catch (t: Throwable) {
                lastError = t
            }
        }
        return Result.failure(lastError ?: RuntimeException("Unable to reach Radio Browser servers"))
    }

    private fun coverForTag(tags: String, idx: Int): Int {
        val t = tags.lowercase()
        return when {
            t.contains("lofi") || t.contains("lo-fi") || t.contains("study") -> R.drawable.cover_rainy
            t.contains("jazz") || t.contains("blues") || t.contains("soul") -> R.drawable.cover_indigo
            t.contains("ambient") || t.contains("classical") || t.contains("meditation") -> R.drawable.cover_solar
            t.contains("house") || t.contains("edm") || t.contains("dance") || t.contains("electronic") -> R.drawable.cover_velvet
            t.contains("synth") || t.contains("retro") || t.contains("bollywood") || t.contains("hindi") -> R.drawable.cover_midnight
            t.contains("acoustic") || t.contains("folk") || t.contains("chill") -> R.drawable.cover_autumn
            else -> listOf(
                R.drawable.cover_midnight, R.drawable.cover_rainy, R.drawable.cover_solar,
                R.drawable.cover_velvet, R.drawable.cover_indigo, R.drawable.cover_autumn
            )[idx % 6]
        }
    }
}
