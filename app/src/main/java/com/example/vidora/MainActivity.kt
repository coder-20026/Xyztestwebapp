package com.example.vidora

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.os.Bundle
import android.text.Html
import android.view.*
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import coil.load
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.FullscreenListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

data class Video(val id: String, val title: String, val channel: String, val thumb: String)

class MainActivity : GuardActivity() {
    override fun onTick() { if (Remote.blocked) closePlayer() }

    private val videos = mutableListOf<Video>()
    private lateinit var adapter: BaseAdapter
    private lateinit var playerView: YouTubePlayerView
    private lateinit var nowPlaying: TextView
    private lateinit var watchBox: LinearLayout
    private var player: YouTubePlayer? = null
    private var pendingId: String? = null
    private var exitFull: (() -> Unit)? = null
    private var query = ""
    private var category = ""
    private var nextPage = ""
    private var loading = false
    private var request = 0
    private lateinit var banner: TextView
    private lateinit var empty: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { fitsSystemWindows = true }
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val full = FrameLayout(this).apply { visibility = View.GONE }

        val search = EditText(this).apply {
            hint = "Search videos"
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setOnEditorActionListener { v, _, _ ->
                query = v.text.toString().trim()
                load(reset = true)
                getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken, 0)
                true
            }
        }
        search.visibility = View.GONE
        val top = TextView(this).apply {
            text = "Vidora"
            textSize = 22f
            setTextColor(Color.rgb(45, 212, 191))
            setPadding(dp(14), dp(12), dp(14), dp(8))
        }
        val chips = LinearLayout(this)
        listOf("All" to "", "Music" to "10", "Gaming" to "20", "Entertainment" to "24").forEach { (name, cat) ->
            chips.addView(Button(this).apply {
                text = name
                isAllCaps = false
                setOnClickListener {
                    category = cat
                    query = ""
                    search.setText("")
                    load(reset = true)
                }
            })
        }
        val chipBar = HorizontalScrollView(this).apply { addView(chips) }
        fun tab(name: String, action: () -> Unit) = TextView(this).apply {
            text = name
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(14))
            setOnClickListener { action() }
        }
        val nav = LinearLayout(this)
        listOf(
            tab("⌂ Home") {
                search.visibility = View.GONE
                search.setText("")
                query = ""
                category = ""
                load(reset = true)
            },
            tab("▶ Shorts") { startActivity(Intent(this, ShortsActivity::class.java)) },
            tab("👤 Profile") {
                android.app.AlertDialog.Builder(this)
                    .setTitle("Profile")
                    .setMessage("Guest user. Sign-in abhi available nahi hai.")
                    .setPositiveButton("OK", null)
                    .show()
            }
        ).forEach { nav.addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        playerView = YouTubePlayerView(this).apply { enableAutomaticInitialization = false }
        nowPlaying = TextView(this).apply { textSize = 17f; setPadding(dp(12), dp(8), dp(12), dp(12)) }
        watchBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            addView(playerView)
            addView(nowPlaying)
        }

        adapter = object : BaseAdapter() {
            override fun getCount() = videos.size
            override fun getItem(i: Int) = videos[i]
            override fun getItemId(i: Int) = i.toLong()
            override fun getView(i: Int, old: View?, parent: ViewGroup): View {
                val row = old as LinearLayout? ?: card()
                val v = videos[i]
                (row.getChildAt(0) as ImageView).load(v.thumb)
                val info = row.getChildAt(1) as LinearLayout
                (info.getChildAt(0) as TextView).text = v.channel.take(1).uppercase()
                val texts = info.getChildAt(1) as LinearLayout
                (texts.getChildAt(0) as TextView).text = v.title
                (texts.getChildAt(1) as TextView).text = v.channel
                return row
            }
        }
        val list = ListView(this).apply {
            adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, i, _ -> play(videos[i]) }
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(v: AbsListView, state: Int) {}
                override fun onScroll(v: AbsListView, first: Int, visible: Int, total: Int) {
                    if (total > 0 && first + visible >= total - 3 && nextPage.isNotEmpty()) load(reset = false)
                }
            })
        }

        val searchIcon = TextView(this).apply {
            text = "🔍"
            textSize = 22f
            contentDescription = "Search"
            setPadding(dp(16), dp(10), dp(16), dp(8))
            setOnClickListener {
                player?.pause()
                pendingId = null
                watchBox.visibility = View.GONE
                search.visibility = View.VISIBLE
                search.requestFocus()
                search.post {
                    getSystemService(InputMethodManager::class.java)
                        .showSoftInput(search, InputMethodManager.SHOW_IMPLICIT)
                }
            }
        }
        val header = LinearLayout(this)
        header.addView(top, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(searchIcon)
        banner = TextView(this).apply {
            textSize = 16f
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setBackgroundColor(Color.rgb(19, 78, 74))
            setTextColor(Color.WHITE)
            visibility = View.GONE
        }
        empty = TextView(this).apply {
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(32), dp(32), dp(32))
            setOnClickListener { Remote.retry(); load(true) }
        }
        page.addView(header)
        page.addView(banner)
        page.addView(search)
        page.addView(watchBox)
        page.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(empty, LinearLayout.LayoutParams(-1, 0, 1f))
        list.emptyView = empty
        page.addView(nav)
        root.addView(page)
        root.addView(full)
        setContentView(root)

        playerView.addFullscreenListener(object : FullscreenListener {
            override fun onEnterFullscreen(fullscreenView: View, exitFullscreen: () -> Unit) {
                exitFull = exitFullscreen
                page.visibility = View.GONE
                full.visibility = View.VISIBLE
                full.addView(fullscreenView)
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            }
            override fun onExitFullscreen() {
                exitFull = null
                full.removeAllViews()
                full.visibility = View.GONE
                page.visibility = View.VISIBLE
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        })
        lifecycle.addObserver(playerView)
        playerView.initialize(object : AbstractYouTubePlayerListener() {
            override fun onReady(youTubePlayer: YouTubePlayer) {
                player = youTubePlayer
                pendingId?.let { youTubePlayer.loadVideo(it, 0f) }
            }
            override fun onVideoId(youTubePlayer: YouTubePlayer, videoId: String) {
                if (videoId != pendingId) youTubePlayer.pause()
            }
            override fun onStateChange(youTubePlayer: YouTubePlayer, state: PlayerConstants.PlayerState) {
                if (state == PlayerConstants.PlayerState.PLAYING && (Remote.blocked || pendingId == null)) youTubePlayer.pause()
            }
            override fun onError(youTubePlayer: YouTubePlayer, error: PlayerConstants.PlayerError) {
                toast("Ye video yahan play nahi ho sakta ($error)")
            }
        }, IFramePlayerOptions.Builder(this).controls(1).fullscreen(1).build())

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    exitFull != null -> exitFull?.invoke()
                    watchBox.visibility == View.VISIBLE -> {
                        player?.pause()
                        pendingId = null
                        watchBox.visibility = View.GONE
                    }
                    else -> finish()
                }
            }
        })
        Remote.start(this)
    }

    private fun card() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP },
            LinearLayout.LayoutParams(-1, dp(210)))
        val info = LinearLayout(context).apply { setPadding(dp(12), dp(10), dp(12), dp(20)) }
        info.addView(TextView(context).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.rgb(15, 118, 110))
            }
        }, LinearLayout.LayoutParams(dp(38), dp(38)))
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, 0, 0)
        }
        texts.addView(TextView(context).apply {
            textSize = 15f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(Color.WHITE)
        })
        texts.addView(TextView(context).apply { textSize = 12f })
        info.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        addView(info)
    }

    private fun play(v: Video) {
        if (Remote.blocked) { toast("Admin ne videos abhi band kiye hain"); return }
        pendingId = v.id
        nowPlaying.text = v.title
        watchBox.visibility = View.VISIBLE
        player?.loadVideo(v.id, 0f)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun load(reset: Boolean) {
        val id = ++request
        val text = query
        if (videos.isEmpty()) empty.text = "Videos load ho rahe hain…"
        thread {
            val result = runCatching {
                val all = Remote.catalog(false)
                all to all.filter { it.title.contains(text, true) || it.channel.contains(text, true) }
            }
            runOnUiThread {
                if (id != request) return@runOnUiThread
                result.onSuccess { (all, found) ->
                    if (all.none { it.id == pendingId }) closePlayer()
                    videos.clear()
                    videos.addAll(found)
                    empty.text = when {
                        all.isNotEmpty() -> "Search se koi approved video nahi mila."
                        !Remote.paired -> "Videos dekhne ke liye pehle is phone ko pair karein."
                        else -> "Abhi koi approved video nahi hai. Admin se video ya channel add karwayein."
                    }
                    adapter.notifyDataSetChanged()
                }.onFailure {
                    closePlayer()
                    videos.clear()
                    adapter.notifyDataSetChanged()
                    empty.text = "Videos load nahi hue. Internet ya YouTube quota check karein.\n\nDobara koshish ke liye tap karein."
                }
            }
        }
    }

    private fun stopIfNeeded() {
        if (Remote.blocked) closePlayer()
    }

    private fun closePlayer() {
        if (pendingId == null) return
        player?.pause()
        pendingId = null
        watchBox.visibility = View.GONE
    }

    override fun onResume() {
        super.onResume()
        Remote.onChange = { runOnUiThread { showStatus(); load(true); stopIfNeeded() } }
    }

    override fun onPause() {
        Remote.onChange = {}
        super.onPause()
    }

    private fun showStatus() {
        val lines = mutableListOf<String>()
        if (!Remote.paired && Remote.code.isNotEmpty()) lines += "Pairing code: ${Remote.code}\nPair karne par admin tay karega ki is app mein kaunse videos chalein, playback band kar sakega aur app ka online time dekh sakega. Manzoor ho tabhi code dein."
        if (Remote.status.isNotEmpty()) lines += Remote.status
        banner.text = lines.joinToString("\n\n")
        banner.visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE
    }
}
