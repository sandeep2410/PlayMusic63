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
 * Completely free, open, ad-free, and requires no API key.
 */
object RadioBrowserClient {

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

    suspend fun fetchCategory(spec: String, limit: Int = 30): Result<List<Track>> = withContext(Dispatchers.IO) {
        val path = when {
            spec == "top" -> "/json/stations/topvote/$limit"
            spec.startsWith("country:") -> {
                val code = spec.removePrefix("country:")
                "/json/stations/bycountrycodeexact/$code?order=votes&reverse=true&hidebroken=true&limit=$limit"
            }
            spec.startsWith("tag:") -> {
                val tag = URLEncoder.encode(spec.removePrefix("tag:"), "UTF-8")
                "/json/stations/bytag/$tag?order=votes&reverse=true&hidebroken=true&limit=$limit"
            }
            else -> "/json/stations/topvote/$limit"
        }
        requestStations(path)
    }

    suspend fun searchStations(query: String, limit: Int = 30): Result<List<Track>> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query.trim(), "UTF-8")
        requestStations("/json/stations/search?name=$q&order=votes&reverse=true&hidebroken=true&limit=$limit")
    }

    private fun requestStations(path: String): Result<List<Track>> {
        var lastError: Throwable? = null
        for (base in mirrors) {
            try {
                val conn = (URL(base + path).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 7000
                    readTimeout = 8000
                    setRequestProperty("User-Agent", "PLAY-Android-OfflineRadio/6.4.0")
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
                val out = mutableListOf<Track>()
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
                    val favicon = obj.optString("favicon").trim().takeIf { it.startsWith("https://", ignoreCase = true) }

                    out.add(
                        Track(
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
                return Result.success(out)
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
