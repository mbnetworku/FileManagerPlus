package com.mbclone.tvfm

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.util.concurrent.Executors

/**
 * Full-screen picture viewer. LEFT/RIGHT show the previous or next picture; OK opens the buttons for zoom, turning,
 * slideshow and editing. While zoomed in, the arrows move around the picture.
 */
class ImageViewerActivity : AppCompatActivity() {
    private lateinit var paths: List<String>
    private var idx = 0
    private lateinit var img: ImageView
    private lateinit var caption: TextView
    private lateinit var bar: LinearLayout
    private val pool = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())
    private var token = 0
    private var bmp: Bitmap? = null
    private var zoom = 1f
    private var playing = false
    private val next = Runnable { if (playing) { idx = (idx + 1) % paths.size; show(); planNext() } }
    private val hideCaption = Runnable { caption.visibility = View.GONE }

    /** Builds the picture, the caption and the hidden button bar. */
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        paths = intent.getStringArrayListExtra("paths") ?: emptyList()
        idx = b?.getInt("idx") ?: intent.getIntExtra("index", 0)
        val f = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        img = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        img.setOnClickListener { toggleBar() }                                   // touch
        img.isFocusable = false
        caption = TextView(this).apply {
            setTextColor(Color.WHITE); setBackgroundColor(0x8C000000.toInt()); textSize = 13f
            setPadding(Ui.dp(context, 20), Ui.dp(context, 9), Ui.dp(context, 20), Ui.dp(context, 9))
        }
        bar = LinearLayout(this).apply {
            background = getDrawable(R.drawable.glass_bar); setPadding(Ui.dp(context, 6), Ui.dp(context, 6), Ui.dp(context, 6), Ui.dp(context, 6)); visibility = View.GONE
        }
        listOf(Act("Previous", R.drawable.ic_back) { step(-1) }, Act("Next", R.drawable.ic_chevron) { step(1) }, Act("Zoom", R.drawable.ic_search) { zoomIn() },
            Act("Turn", R.drawable.ic_rotate) { turn() }, Act("Slideshow", R.drawable.ic_play) { slideshow() },
            Act("Edit", R.drawable.ic_edit) { startActivity(Intent(this, PhotoEditorActivity::class.java).putExtra("path", paths[idx])) }
        ).forEach { bar.addView(Ui.iconButton(this, it, R.drawable.bg_button, 38), LinearLayout.LayoutParams(-2, Ui.dp(this, 38)).apply { setMargins(Ui.dp(this@ImageViewerActivity, 2), 0, Ui.dp(this@ImageViewerActivity, 2), 0) }) }
        f.addView(img, ViewGroup.LayoutParams(-1, -1))
        f.addView(caption, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        f.addView(bar, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = Ui.dp(this@ImageViewerActivity, 22) })
        setContentView(f)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            /** BACK closes one thing at a time: slideshow, buttons, zoom, then the viewer. */
            override fun handleOnBackPressed() = when { playing -> slideshow(); bar.visibility == View.VISIBLE -> toggleBar(); zoom > 1f -> { zoom = 1f; place() }; else -> finish() }
        })
        show()
    }

    override fun onSaveInstanceState(o: Bundle) { o.putInt("idx", idx); super.onSaveInstanceState(o) }
    override fun onStop() { super.onStop(); if (playing) slideshow() }
    override fun onDestroy() { ui.removeCallbacksAndMessages(null); pool.shutdownNow(); super.onDestroy() }

    /** Loads and shows the current picture in the background. */
    private fun show() {
        if (paths.isEmpty()) { finish(); return }
        idx = idx.coerceIn(0, paths.size - 1)
        val file = File(paths[idx])
        say("${file.name}     ${idx + 1} of ${paths.size}     OK shows the buttons")
        val my = ++token
        val px = maxOf(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        pool.execute {
            val loaded = try { Thumbs.picture(file, px) } catch (_: Throwable) { null }
            runOnUiThread {
                if (my != token || isDestroyed) return@runOnUiThread
                bmp = loaded; zoom = 1f; img.setImageBitmap(loaded); place()
                if (loaded == null) { ui.removeCallbacks(hideCaption); caption.visibility = View.VISIBLE; caption.text = "${file.name} cannot be shown. The file may be damaged or of an unknown type." }
            }
        }
    }

    /** Shows the caption for a few seconds. */
    private fun say(text: String) { caption.text = text; caption.visibility = View.VISIBLE; ui.removeCallbacks(hideCaption); ui.postDelayed(hideCaption, 3500) }

    /** Applies the zoom and keeps the picture from being moved off the screen. */
    private fun place(dx: Float = 0f, dy: Float = 0f) {
        img.scaleX = zoom; img.scaleY = zoom
        if (zoom <= 1f) { img.translationX = 0f; img.translationY = 0f; return }
        val mx = img.width * (zoom - 1) / 2; val my = img.height * (zoom - 1) / 2
        img.translationX = (img.translationX + dx).coerceIn(-mx, mx); img.translationY = (img.translationY + dy).coerceIn(-my, my)
    }

    private fun step(by: Int) { val n = idx + by; if (n in paths.indices) { idx = n; show() } }

    /** Steps through 1x, 2x, 3x and back, and hides the buttons so the arrows can move the picture. */
    private fun zoomIn() { zoom = if (zoom >= 3f) 1f else zoom + 1f; place(); if (zoom > 1f) { if (bar.visibility == View.VISIBLE) toggleBar(); say("${zoom.toInt()}×     Arrows move the picture, BACK zooms out") } }

    /** Turns the picture on screen a quarter to the right; the file is not changed. */
    private fun turn() { val b = bmp ?: return; bmp = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(90f) }, true); img.setImageBitmap(bmp); zoom = 1f; place() }

    /** Starts or stops showing the next picture every five seconds. */
    private fun slideshow() {
        playing = !playing
        if (playing) { window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); if (bar.visibility == View.VISIBLE) toggleBar(); say("Slideshow     BACK stops it"); planNext() }
        else { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); ui.removeCallbacks(next); say("Slideshow stopped") }
    }

    private fun planNext() { ui.removeCallbacks(next); ui.postDelayed(next, 5000) }

    /** Shows or hides the buttons. */
    private fun toggleBar() { val on = bar.visibility != View.VISIBLE; bar.visibility = if (on) View.VISIBLE else View.GONE; if (on) bar.getChildAt(1).requestFocus() }

    /** Remote keys while the buttons are hidden. */
    override fun onKeyDown(code: Int, ev: KeyEvent): Boolean {
        if (paths.isEmpty() || bar.visibility == View.VISIBLE) return super.onKeyDown(code, ev)
        val move = img.width / 6f
        when (code) {
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (zoom > 1f) place(dx = -move) else step(1)
            KeyEvent.KEYCODE_DPAD_LEFT -> if (zoom > 1f) place(dx = move) else step(-1)
            KeyEvent.KEYCODE_DPAD_UP -> if (zoom > 1f) place(dy = move) else return super.onKeyDown(code, ev)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (zoom > 1f) place(dy = -move) else toggleBar()
            KeyEvent.KEYCODE_MEDIA_NEXT -> step(1)
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> step(-1)
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> slideshow()
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO -> toggleBar()
            else -> return super.onKeyDown(code, ev)
        }
        return true
    }
}
