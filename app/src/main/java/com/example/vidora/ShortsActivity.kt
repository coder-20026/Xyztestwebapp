package com.example.vidora

import android.graphics.Color
import android.os.Bundle
import android.view.View
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.text.Html
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.content.Context
import android.widget.*
import androidx.activity.ComponentActivity
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.PlayerConstants
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.YouTubePlayer
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.listeners.AbstractYouTubePlayerListener
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.options.IFramePlayerOptions
import com.pierfrancescosoffritti.androidyoutubeplayer.core.player.views.YouTubePlayerView
import org.json.JSONObject
import java.net.URL
import kotlin.concurrent.thread
import kotlin.math.abs

class ShortsActivity : GuardActivity() {
    override fun onTick() { if (Remote.blocked) player?.pause() }

    private val shorts = mutableListOf<Video>()
    private var index = 0
    private var request = 0
    private lateinit var empty: TextView
    private var player: YouTubePlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val page = SwipeLayout(this) { step -> show(index + step) }.apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            setBackgroundColor(Color.BLACK)
        }
        val view = YouTubePlayerView(this).apply {
            enableAutomaticInitialization = false
        }
        val back = TextView(this).apply {
            text = "←"
            textSize = 28f
            contentDescription = "Back"
            setTextColor(Color.WHITE)
            setPadding(40, 12, 40, 12)
            setOnClickListener { finish() }
        }
        // Back button player ke upar ki kaali patti mein hai
        page.addView(back, LinearLayout.LayoutParams(-2, -2))
        page.addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
        empty = TextView(this).apply {
            text = "Shorts load ho rahe hain…"
            setTextColor(Color.WHITE)
            setPadding(48, 24, 48, 24)
            setOnClickListener { Remote.retry(); load() }
        }
        page.addView(empty, 1)
        setContentView(page)
        Remote.start(this)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }

        lifecycle.addObserver(view)
        view.initialize(object : AbstractYouTubePlayerListener() {
            override fun onReady(youTubePlayer: YouTubePlayer) {
                player = youTubePlayer
                show(index)
            }
            override fun onStateChange(youTubePlayer: YouTubePlayer, state: PlayerConstants.PlayerState) {
                if (state == PlayerConstants.PlayerState.ENDED) show(index + 1)
            }
            override fun onVideoId(youTubePlayer: YouTubePlayer, videoId: String) {
                if (videoId != shorts.getOrNull(index)?.id) youTubePlayer.pause()
            }
            override fun onError(youTubePlayer: YouTubePlayer, error: PlayerConstants.PlayerError) {
                show(index + 1)
            }
        }, IFramePlayerOptions.Builder(this).controls(1).build())
    }

    private fun show(i: Int) {
        if (Remote.blocked) { player?.pause(); toast("Videos abhi band hain"); return }
        val v = shorts.getOrNull(i) ?: return
        index = i
        player?.loadVideo(v.id, 0f)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun load() {
        val id = ++request
        thread {
            val result = runCatching { Remote.catalog(true) }
            runOnUiThread {
                if (id != request) return@runOnUiThread
                result.onSuccess {
                    val current = shorts.getOrNull(index)?.id
                    shorts.clear()
                    shorts.addAll(it)
                    index = shorts.indexOfFirst { v -> v.id == current }.coerceAtLeast(0)
                    if (shorts.none { v -> v.id == current }) {
                        player?.pause()
                        show(0)
                    }
                    empty.text = if (Remote.paired) "Abhi koi approved Short nahi hai." else "Pehle Home screen se phone pair karein."
                    empty.visibility = if (it.isEmpty()) View.VISIBLE else View.GONE
                }.onFailure {
                    player?.pause()
                    shorts.clear()
                    empty.text = "Shorts load nahi hue. Dobara koshish ke liye tap karein."
                    empty.visibility = View.VISIBLE
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        Remote.onChange = { runOnUiThread { if (Remote.blocked) player?.pause(); load() } }
    }

    override fun onPause() {
        Remote.onChange = {}
        super.onPause()
    }
}

// Vertical swipe pakadta hai, simple tap player tak jaane deta hai
class SwipeLayout(context: Context, private val onSwipe: (Int) -> Unit) : LinearLayout(context) {
    private var startX = 0f
    private var startY = 0f
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            startX = e.x
            startY = e.y
        }
        val dy = abs(e.y - startY)
        return e.actionMasked == MotionEvent.ACTION_MOVE && dy > slop && dy > abs(e.x - startX)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_DOWN) {
            startX = e.x
            startY = e.y
        }
        if (e.actionMasked == MotionEvent.ACTION_UP && abs(e.y - startY) > slop * 4) {
            onSwipe(if (e.y < startY) 1 else -1)
        }
        return true
    }

    override fun requestDisallowInterceptTouchEvent(disallow: Boolean) {}
}
