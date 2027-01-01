package com.playmusic63.offline.data

import android.os.Build
import android.text.Html
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Official YouTube Data API v3 search client (zero extra dependencies, HTTPS-only).
 * Uses ONLY the user's own Google Cloud API key stored encrypted via [SecureKeyStore].
 * Results are played solely in the official visible YouTube IFrame embedded player
 * inside [com.playmusic63.offline.ui.YouTubePlayerActivity] — never scraped or extracted.
 */
object YouTubeApiClient {

    data class YouTubeVideo(
        val videoId: String,
        val title: String,
        val channelTitle: String,
        val thumbnailUrl: String?
    )

    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{6,20}$")

    fun isValidVideoId(id: String): Boolean = VIDEO_ID_REGEX.matches(id)

    suspend fun search(
        query: String,
        apiKey: String,
        musicOnly: Boolean = true,
        maxResults: Int = 25
    ): Result<List<YouTubeVideo>> = withContext(Dispatchers.IO) {
        val q = query.trim()
        val key = apiKey.trim()
        if (q.isEmpty()) return@withContext Result.success(emptyList())
        if (key.isEmpty()) return@withContext Result.failure(IllegalStateException("Missing YouTube Data API v3 key"))

        var conn: HttpURLConnection? = null
        try {
            val encodedQ = URLEncoder.encode(q, "UTF-8")
            val encodedKey = URLEncoder.encode(key, "UTF-8")
            val catParam = if (musicOnly) "&videoCategoryId=10" else ""
            val urlStr = "https://www.googleapis.com/youtube/v3/search" +
                "?part=snippet&type=video&videoEmbeddable=true$catParam" +
                "&maxResults=${maxResults.coerceIn(1, 50)}" +
                "&q=$encodedQ&key=$encodedKey"

            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 10000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "PLAY-Android-OfficialEmbed/6.10.0")
            }

            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = runCatching {
                    conn.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                }.getOrNull().orEmpty()
                val reason = parseApiErrorMessage(errBody)
                val friendly = when (code) {
                    400 -> "Invalid API request${if (reason.isNotBlank()) " ($reason)" else " — check your API key"}"
                    403 -> when {
                        reason.contains("quota", ignoreCase = true) -> "Daily YouTube API quota exceeded — try again tomorrow"
                        reason.contains("not been used", ignoreCase = true) || reason.contains("disabled", ignoreCase = true) ->
                            "Enable YouTube Data API v3 in Google Cloud Console for this key"
                        else -> "Access denied${if (reason.isNotBlank()) " ($reason)" else " — check API key restrictions"}"
                    }
                    429 -> "Too many requests — wait a moment and retry"
                    else -> "YouTube API error (HTTP $code)"
                }
                return@withContext Result.failure(IllegalStateException(friendly))
            }

            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val items = JSONObject(body).optJSONArray("items") ?: JSONArray()
            val out = mutableListOf<YouTubeVideo>()
            val seen = HashSet<String>()

            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val vid = item.optJSONObject("id")?.optString("videoId")?.trim().orEmpty()
                if (!isValidVideoId(vid) || !seen.add(vid)) continue
                val snippet = item.optJSONObject("snippet") ?: continue
                val rawTitle = snippet.optString("title").trim()
                val rawChannel = snippet.optString("channelTitle").trim()
                val thumbs = snippet.optJSONObject("thumbnails")
                val thumbUrl = listOf("medium", "high", "default")
                    .firstNotNullOfOrNull { thumbs?.optJSONObject(it)?.optString("url")?.trim() }
                    ?.takeIf { it.startsWith("https://", ignoreCase = true) }

                out.add(
                    YouTubeVideo(
                        videoId = vid,
                        title = unescapeHtml(rawTitle).ifBlank { "YouTube Video" },
                        channelTitle = unescapeHtml(rawChannel).ifBlank { "YouTube" },
                        thumbnailUrl = thumbUrl
                    )
                )
            }
            Result.success(out)
        } catch (t: Throwable) {
            // Never echo request URL (which holds API key) in any error message!
            val msg = t.message?.takeIf { !it.contains("key=", ignoreCase = true) }
                ?: "Network error — check internet connection"
            Result.failure(IllegalStateException(msg))
        } finally {
            conn?.disconnect()
        }
    }

    fun toJsonArray(videos: List<YouTubeVideo>): String {
        val arr = JSONArray()
        videos.take(30).forEach { v ->
            arr.put(
                JSONObject().apply {
                    put("id", v.videoId)
                    put("title", v.title)
                    put("channel", v.channelTitle)
                    put("thumb", v.thumbnailUrl.orEmpty())
                }
            )
        }
        return arr.toString()
    }

    fun fromJsonArray(raw: String?): List<YouTubeVideo> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (!isValidVideoId(id)) continue
                    add(
                        YouTubeVideo(
                            videoId = id,
                            title = o.optString("title").ifBlank { "YouTube Video" },
                            channelTitle = o.optString("channel").ifBlank { "YouTube" },
                            thumbnailUrl = o.optString("thumb").trim().takeIf { it.startsWith("https://", ignoreCase = true) }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun parseApiErrorMessage(body: String): String {
        if (body.isBlank()) return ""
        return runCatching {
            JSONObject(body).optJSONObject("error")?.optString("message")?.trim().orEmpty()
        }.getOrDefault("")
    }

    private fun unescapeHtml(text: String): String {
        if (text.isEmpty() || !text.contains("&")) return text
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString()
            } else {
                @Suppress("DEPRECATION")
                Html.fromHtml(text).toString()
            }
        }.getOrDefault(text)
    }
}
