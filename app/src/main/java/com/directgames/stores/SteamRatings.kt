package com.directgames.stores

import com.directgames.core.Paths
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.Normalizer

/**
 * How Steam's users rate its games, as the store page says it, kept on the phone for a month so that the order also holds
 * offline. From Bannerlator (GPL-3.0).
 */
object SteamRatings {
    /** [percent] in favour of [total] reviews, under Steam's [label]; percent -1: too few for a rating. */
    class Rating(val percent: Int, val total: Int, val label: String, val at: Long)

    /** From this many reviews a game is ranked. */
    const val RANKED = 500
    private const val SHOWN = 10
    private const val OLD_MS = 30L * 24 * 3600_000
    /** Best first; how the headings follow each other. */
    val LABELS = listOf("Overwhelmingly Positive", "Very Positive", "Positive", "Mostly Positive", "Mixed", "Mostly Negative", "Negative", "Very Negative", "Overwhelmingly Negative")

    /** For tests: what the net answers. */
    internal var get: (String) -> String = { address ->
        val c = (URL(address).openConnection() as HttpURLConnection).apply { connectTimeout = 10_000; readTimeout = 20_000 }
        if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
        c.inputStream.use { it.readBytes().decodeToString() }
    }

    private val file get() = File(Paths.files, "stores/steam-ratings.json")
    private var kept: JSONObject? = null
    @Synchronized private fun all() = kept ?: runCatching { JSONObject(file.readText()) }.getOrDefault(JSONObject()).also { kept = it }
    @Synchronized private fun keep(how: JSONObject.() -> Unit) { val a = all().apply(how); file.apply { parentFile!!.mkdirs() }.writeText(a.toString()) }
    @Synchronized internal fun forget() { kept = null }

    /** The grid's order as the user left it. */
    var byRating: Boolean
        get() = all().optBoolean("byRating")
        set(v) = keep { put("byRating", v) }

    @Synchronized fun of(app: String): Rating? = all().optJSONObject("games")?.optJSONObject(app)?.let { Rating(it.optInt("p", -1), it.optInt("n"), it.optString("l"), it.optLong("at")) }

    /** Which of [apps] are not known, or were asked about too long ago. */
    fun missing(apps: List<String>, now: Long = System.currentTimeMillis()) = apps.filter { a -> a.toIntOrNull() != null && of(a).let { it == null || now - it.at > OLD_MS } }

    /** Asks Steam's store about [apps], at most a hundred. Off the main thread; throws when nothing could be learned. */
    fun fetch(apps: List<String>, now: Long = System.currentTimeMillis()) {
        val ids = JSONArray().apply { apps.forEach { put(JSONObject().put("appid", it.toInt())) } }
        val input = JSONObject().put("ids", ids).put("context", JSONObject().put("language", "english").put("country_code", "US").put("steam_realm", 1))
            .put("data_request", JSONObject().put("include_reviews", true))
        val answer = JSONObject(get("https://api.steampowered.com/IStoreBrowseService/GetItems/v1?input_json=" + URLEncoder.encode(input.toString(), "UTF-8")))
        val items = answer.getJSONObject("response").getJSONArray("store_items")
        if (items.length() == 0) throw java.io.IOException("Steam said nothing")
        val told = (0 until items.length()).map { items.getJSONObject(it) }.associateBy { it.optString("appid").ifEmpty { it.optString("id") } }
        keep {
            val games = optJSONObject("games") ?: JSONObject().also { put("games", it) }
            for (app in apps) {
                val reviews = told[app]?.takeIf { it.optInt("success") == 1 }?.optJSONObject("reviews")?.optJSONObject("summary_filtered")
                val total = reviews?.optInt("review_count") ?: 0
                val percent = if (total >= SHOWN) reviews!!.optInt("percent_positive", -1) else -1
                games.put(app, JSONObject().put("p", percent).put("n", total).put("l", reviews?.optString("review_score_label").orEmpty()).put("at", now))
            }
        }
    }

    /** The heading a game stands under, or null: not enough reviews to be ranked. */
    fun group(r: Rating?): String? {
        if (r == null || r.percent < 0 || r.total < RANKED) return null
        return r.label.takeIf { it in LABELS } ?: when {
            r.percent >= 95 -> LABELS[0]; r.percent >= 80 -> "Very Positive"; r.percent >= 70 -> "Mostly Positive"; r.percent >= 40 -> "Mixed"
            r.percent >= 20 -> "Mostly Negative"; else -> "Overwhelmingly Negative"
        }
    }

    /** "witcher 3" finds "The Witcher® 3": every word, in any order, whatever the capitals and accents. */
    fun matches(name: String, search: String): Boolean {
        fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()
        val there = plain(name)
        return plain(search).split(Regex("\\s+")).all { it in there }
    }
}
