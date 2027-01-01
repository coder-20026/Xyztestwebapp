package com.example.vidora

import android.content.Intent
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import java.util.Calendar
import java.util.TimeZone
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Schedule: phone ki ghadi, India time. Raat paar karne wala time (21:00-07:00) bhi chalta hai. */
fun scheduled(name: String): Boolean {
    val s = Remote.config.optJSONObject("schedules")?.optJSONObject(name) ?: return false
    if (!s.optBoolean("on")) return false
    val c = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
    val now = "%02d:%02d".format(java.util.Locale.US, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    val from = s.optString("start")
    val to = s.optString("end")
    return if (from <= to) now >= from && now < to else now >= from || now < to
}

fun android.content.Context.guardPrefs() = getSharedPreferences("guard", 0)

fun android.content.Context.isLocked() =
    (Remote.config.optBoolean("locked") || scheduled("lock")) &&
        System.currentTimeMillis() > guardPrefs().getLong("unlockUntil", 0)

abstract class GuardActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var applied = -1f
    private val tick = object : Runnable {
        override fun run() {
            val target = if (Remote.config.optBoolean("gray") || scheduled("gray")) 1f else 0f
            var level = guardPrefs().getFloat("gray", 0f)
            // 60 second mein dheere-dheere badlav
            level = if (level < target) minOf(target, level + 1f / 60) else maxOf(target, level - 1f / 60)
            guardPrefs().edit().putFloat("gray", level).apply()
            if (level != applied) {
                applied = level
                val paint = Paint().apply {
                    colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1f - level) })
                }
                window.decorView.setLayerType(if (level == 0f) View.LAYER_TYPE_NONE else View.LAYER_TYPE_HARDWARE, paint)
            }
            if (isLocked()) startActivity(Intent(this@GuardActivity, LockActivity::class.java))
            onTick()
            handler.postDelayed(this, 1000)
        }
    }

    open fun onTick() {}

    override fun onResume() {
        super.onResume()
        handler.post(tick)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        super.onPause()
    }
}

class LockActivity : ComponentActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private val check = object : Runnable {
        override fun run() {
            if (!isLocked()) finish() else handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Remote.start(this)
        val message = TextView(this).apply {
            text = "🔒 App locked hai"
            textSize = 22f
            gravity = Gravity.CENTER
        }
        val input = EditText(this).apply {
            hint = "6 digit PIN"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            gravity = Gravity.CENTER
        }
        val button = Button(this).apply {
            text = "15 minute ke liye kholein"
            setOnClickListener { verify(input.text.toString(), message); input.setText("") }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(60, 60, 60, 60)
            addView(message)
            addView(input)
            addView(button)
        })
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { moveTaskToBack(true) }
        })
    }

    private fun verify(entry: String, message: TextView) {
        val prefs = guardPrefs()
        if (System.currentTimeMillis() < prefs.getLong("waitUntil", 0)) {
            message.text = "Thodi der baad koshish karein"
            return
        }
        val pin = Remote.config.optJSONObject("pin")
        if (pin == null) {
            message.text = "PIN set nahi hai. Admin se unlock karwayein."
            return
        }
        val spec = PBEKeySpec(entry.toCharArray(), pin.getString("salt").toByteArray(), 100000, 160)
        val hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        if (hash == pin.getString("hash")) {
            prefs.edit().putLong("unlockUntil", System.currentTimeMillis() + 900000).putInt("wrong", 0).apply()
            finish()
        } else {
            val wrong = prefs.getInt("wrong", 0) + 1
            prefs.edit().putInt("wrong", wrong)
                .putLong("waitUntil", if (wrong >= 5) System.currentTimeMillis() + 60000 else 0).apply()
            message.text = "Galat PIN"
        }
    }

    override fun onResume() {
        super.onResume()
        handler.post(check)
    }

    override fun onPause() {
        handler.removeCallbacks(check)
        super.onPause()
    }
}
