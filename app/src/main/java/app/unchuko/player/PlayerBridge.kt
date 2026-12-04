package app.unchuko.player

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** JS → Kotlin messages from `assets/player/player.js` (posted via the `unchuko` web message listener). */
sealed interface PlayerMessage {
    data class Position(val ms: Long) : PlayerMessage
    data object Paused : PlayerMessage
    data object Ended : PlayerMessage
    data object RequestPip : PlayerMessage
    data object RequestAudioOnly : PlayerMessage
}

private val messageJson = Json { ignoreUnknownKeys = true }

/** Parses one message; unknown types, missing fields and malformed JSON give null. */
fun parsePlayerMessage(json: String): PlayerMessage? {
    val obj = try {
        messageJson.parseToJsonElement(json) as? JsonObject
    } catch (_: SerializationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    } ?: return null
    val type = (obj["type"] as? JsonPrimitive)?.contentOrNull ?: return null
    return when (type) {
        "position" -> (obj["ms"] as? JsonPrimitive)?.longOrNull?.takeIf { it >= 0 }?.let { PlayerMessage.Position(it) }
        "paused" -> PlayerMessage.Paused
        "ended" -> PlayerMessage.Ended
        "requestPip" -> PlayerMessage.RequestPip
        "requestAudioOnly" -> PlayerMessage.RequestAudioOnly
        else -> null
    }
}

/** Kotlin → JS payloads (delivered with `evaluateJavascript("window.unchukoReceive(<json>)")`). */
object PlayerCommands {
    data class Chapter(val startMs: Long, val title: String)
    /** [src] is `https://appassets.androidplatform.net/subs/<id>/<lang>`. */
    data class Subtitle(val label: String, val lang: String, val src: String)

    fun load(
        src: String,
        startMs: Long,
        title: String,
        meta: String,
        chapters: List<Chapter>,
        subtitles: List<Subtitle>,
        colors: Map<String, String>,
        messaging: Boolean,
    ): String = buildJsonObject {
        put("type", "load")
        put("src", src)
        put("startMs", startMs)
        put("title", title)
        put("meta", meta)
        put("messaging", messaging)
        put("chapters", JsonArray(chapters.map { buildJsonObject { put("startMs", it.startMs); put("title", it.title) } }))
        put("subtitles", JsonArray(subtitles.map {
            buildJsonObject { put("label", it.label); put("lang", it.lang); put("src", it.src) }
        }))
        put("colors", JsonObject(colors.mapValues { JsonPrimitive(it.value) }))
    }.toString()

    fun pip(active: Boolean): String = buildJsonObject { put("type", "pip"); put("active", active) }.toString()

    /** Script that hands [payload] (a JSON object literal) to the page. */
    fun script(payload: String): String = "window.unchukoReceive && window.unchukoReceive($payload);"
}
