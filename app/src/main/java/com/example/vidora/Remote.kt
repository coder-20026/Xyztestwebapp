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
    @Volatile var onChange: () -> Unit = {}
    @Volatile var code = ""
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
        thread(isDaemon = true) {
            while (true) {
                runCatching {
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
                    val device = http("$db/devices/$uid.json?auth=$token")
                    if (device == "null") {
                        if (code.isEmpty()) {
                            val next = (100000..999999).random().toString()
                            http("$db/pairing/$next.json?auth=$token", "PUT", "\"$uid\"")
                            code = next
                            onChange()
                        }
                        update(prefs, JSONObject())
                    } else {
                        code = ""
                        http("$db/devices/$uid/lastSeen.json?auth=$token", "PUT", "{\".sv\":\"timestamp\"}")
                        update(prefs, JSONObject(device).optJSONObject("config") ?: JSONObject())
                    }
                }
                Thread.sleep(15000)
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
        list.filter { it.getString("type") == channel }.forEach { entry ->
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
        }
        return result.distinctBy { it.id }.also { synchronized(cache) { cache[signature] = it } }
    }
}
