package com.example.vidora

import android.content.Context
import android.text.Html
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

object Remote {
    @Volatile var config = JSONObject()
    // Register karte hi callback chalta hai, taaki pehle aaya update miss na ho
    @Volatile var onChange: () -> Unit = {}
        set(value) { field = value; value() }
    @Volatile var code = ""
    @Volatile var status = "Firebase se connect ho raha hai…"
    @Volatile var paired = false
    private var worker: Thread? = null

    fun retry() { worker?.interrupt() }
    private var token = ""
    private var tokenAt = 0L
    private var started = false

    val blocked get() = config.optBoolean("blocked")

    private fun http(url: String, method: String = "GET", body: String? = null, form: Boolean = false): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 10000
        c.readTimeout = 10000
        c.requestMethod = method
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", if (form) "application/x-www-form-urlencoded" else "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    fun start(context: Context) {
        if (started) return
        started = true
        val prefs = context.applicationContext.getSharedPreferences("remote", 0)
        config = JSONObject(prefs.getString("config", "{}")!!)
        val key = BuildConfig.FIREBASE_API_KEY
        val db = BuildConfig.FIREBASE_DB_URL.trimEnd('/')
        paired = prefs.getBoolean("paired", false)
        if (key.isBlank() || db.isBlank()) {
            status = "Setup adhoora hai: is APK mein Firebase ki values nahi hain."
            onChange()
            return
        }
        worker = thread(isDaemon = true) {
            var wait = 5000L
            while (true) {
                var step = "Firebase login"
                val before = "$status|$code|$paired"
                try {
                    var uid = prefs.getString("uid", "")!!
                    if (uid.isEmpty()) {
                        val r = JSONObject(http("https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=$key", "POST", "{\"returnSecureToken\":true}"))
                        uid = r.getString("localId")
                        prefs.edit().putString("uid", uid).putString("refresh", r.getString("refreshToken")).apply()
                    }
                    if (System.currentTimeMillis() - tokenAt > 3000000) {
                        token = JSONObject(http("https://securetoken.googleapis.com/v1/token?key=$key", "POST",
                            "grant_type=refresh_token&refresh_token=${prefs.getString("refresh", "")}", true)).getString("id_token")
                        tokenAt = System.currentTimeMillis()
                    }
                    step = "Database"
                    val device = http("$db/devices/$uid.json?auth=$token")
                    if (device == "null") {
                        paired = false
                        update(prefs, JSONObject())
                        if (code.isEmpty()) {
                            step = "Pairing code"
                            val next = (100000..999999).random().toString()
                            http("$db/pairing/$next.json?auth=$token", "PUT", "\"$uid\"")
                            code = next
                        }
                    } else {
                        paired = true
                        code = ""
                        update(prefs, JSONObject(device).optJSONObject("config") ?: JSONObject())
                        http("$db/devices/$uid/lastSeen.json?auth=$token", "PUT", "{\".sv\":\"timestamp\"}")
                    }
                    prefs.edit().putBoolean("paired", paired).apply()
                    status = ""
                    wait = 5000L
                } catch (e: Exception) {
                    // e.message UI mein nahi dikhate: usme URL, key ya token ho sakta hai
                    val http = e.message?.takeIf { it.startsWith("HTTP ") }
                    if (http == "HTTP 401") tokenAt = 0
                    status = when {
                        http != null -> "$step fail ($http). Firebase setup aur rules check karein."
                        e is java.io.IOException -> "Internet ya server se connection nahi. Dobara koshish ho rahi hai…"
                        else -> "$step fail. Firebase ki values check karein."
                    }
                }
                if ("$status|$code|$paired" != before) onChange()
                try {
                    Thread.sleep(if (status.isEmpty()) 15000L else wait)
                    if (status.isNotEmpty()) wait = (wait * 2).coerceAtMost(60000L)
                } catch (e: InterruptedException) {
                    wait = 5000L
                }
            }
        }
    }

    private fun update(prefs: android.content.SharedPreferences, next: JSONObject) {
        if (next.toString() == config.toString()) return
        config = next
        prefs.edit().putString("config", next.toString()).apply()
        onChange()
    }

    private val cache = HashMap<String, List<Video>>()

    private fun yt(path: String) = JSONObject(http(
        "https://www.googleapis.com/youtube/v3/$path&key=${BuildConfig.YT_API_KEY}")).getJSONArray("items")
        .let { a -> (0 until a.length()).map { a.getJSONObject(it) } }

    private fun video(id: String, s: JSONObject) = Video(
        id,
        Html.fromHtml(s.getString("title"), Html.FROM_HTML_MODE_LEGACY).toString(),
        s.optString("videoOwnerChannelTitle", s.optString("channelTitle")),
        s.optJSONObject("thumbnails")?.optJSONObject("high")?.optString("url") ?: "")

    /** Sirf approved videos. Background thread par call karein. */
    @Synchronized
    fun catalog(shorts: Boolean): List<Video> {
        val items = config.optJSONObject("items") ?: return emptyList()
        val single = if (shorts) "short" else "video"
        val channel = if (shorts) "shortChannel" else "channel"
        val list = items.keys().asSequence().map { items.getJSONObject(it) }.toList()
        val signature = "$shorts" + list.filter { it.getString("type") in listOf(single, channel) }
            .joinToString { it.getString("ref") }
        cache[signature]?.let { return it }
        val result = mutableListOf<Video>()
        list.filter { it.getString("type") == single }.map { it.getString("ref") }.chunked(50).forEach { ids ->
            yt("videos?part=snippet&id=${ids.joinToString(",")}").forEach {
                result += video(it.getString("id"), it.getJSONObject("snippet"))
            }
        }
        var failed = 0
        list.filter { it.getString("type") == channel }.forEach { entry ->
          runCatching {
            var id = entry.getString("ref")
            if (id.startsWith("@")) id = yt("channels?part=id&forHandle=${URLEncoder.encode(id, "UTF-8")}")[0].getString("id")
            var found = yt("playlistItems?part=snippet&maxResults=50&playlistId=UU${id.drop(2)}").map {
                val s = it.getJSONObject("snippet")
                video(s.getJSONObject("resourceId").getString("videoId"), s)
            }
            if (shorts && found.isNotEmpty()) {
                val short = yt("videos?part=contentDetails&id=${found.joinToString(",") { it.id }}").filter {
                    it.getJSONObject("contentDetails").optString("duration").matches(Regex("PT([12]M)?(\\d+S)?|PT3M"))
                }.map { it.getString("id") }.toSet()
                found = found.filter { it.id in short }
            }
            result += found
          }.onFailure { failed++ }
        }
        check(failed == 0 || result.isNotEmpty()) { "Catalog" }
        return result.distinctBy { it.id }.also { if (failed == 0) synchronized(cache) { cache[signature] = it } }
    }
}
