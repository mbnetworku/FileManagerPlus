package com.mbclone.tvfm

import android.app.Activity
import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.abs

/**
 * Zooming and moving a picture that is fitted into [img]. Remote keys call [set] and [move]; [listen] adds the touch
 * gestures: pinch, double tap, drag, and a swipe to the next or previous page.
 */
class ZoomPan(private val img: ImageView, private val most: Float = 6f) {
    var zoom = 1f
        private set

    /** Back to the whole picture. */
    fun reset() { zoom = 1f; img.translationX = 0f; img.translationY = 0f; img.scaleX = 1f; img.scaleY = 1f }

    /** Zooms to [z] around one point of the screen, so that the spot under the fingers stays there. */
    fun set(z: Float, x: Float = img.width / 2f, y: Float = img.height / 2f) {
        val to = z.coerceIn(1f, most)
        if (to <= 1f) { reset(); return }
        val k = to / zoom; val cx = img.width / 2f; val cy = img.height / 2f
        img.translationX = (x - cx) - (x - cx - img.translationX) * k
        img.translationY = (y - cy) - (y - cy - img.translationY) * k
        zoom = to; img.scaleX = to; img.scaleY = to
        move(0f, 0f)
    }

    /** Moves the zoomed picture, and stops at its edges. */
    fun move(dx: Float, dy: Float) {
        val d = img.drawable
        if (zoom <= 1f || d == null || d.intrinsicWidth <= 0 || img.width == 0) return
        val fit = minOf(img.width.toFloat() / d.intrinsicWidth, img.height.toFloat() / d.intrinsicHeight)
        val mx = ((d.intrinsicWidth * fit * zoom - img.width) / 2).coerceAtLeast(0f)
        val my = ((d.intrinsicHeight * fit * zoom - img.height) / 2).coerceAtLeast(0f)
        img.translationX = (img.translationX + dx).coerceIn(-mx, mx)
        img.translationY = (img.translationY + dy).coerceIn(-my, my)
    }

    /** Listens for fingers on [area]: [tap] is a single tap, [swipe] gets +1 for the next and -1 for the previous page. */
    @Suppress("ClickableViewAccessibility")
    fun listen(area: View, tap: () -> Unit, swipe: (Int) -> Unit) {
        val pinch = ScaleGestureDetector(area.context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(d: ScaleGestureDetector): Boolean { set(zoom * d.scaleFactor, d.focusX, d.focusY); return true }
            /** Fingers never close exactly at the full size, so almost full size counts as full size and swiping works again. */
            override fun onScaleEnd(d: ScaleGestureDetector) { if (zoom < 1.2f) reset() }
        })
        val finger = GestureDetector(area.context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean { tap(); return true }
            override fun onDoubleTap(e: MotionEvent): Boolean { if (zoom > 1f) reset() else set(2.5f, e.x, e.y); return true }
            override fun onScroll(a: MotionEvent?, b: MotionEvent, dx: Float, dy: Float): Boolean { move(-dx, -dy); return true }
            override fun onFling(a: MotionEvent?, b: MotionEvent, vx: Float, vy: Float): Boolean {
                if (zoom > 1f || pinch.isInProgress || b.pointerCount > 1) return false
                val v = if (abs(vx) > abs(vy)) vx else vy          // sideways or up and down, both turn the page
                swipe(if (v < 0) 1 else -1); return true
            }
        })
        area.setOnTouchListener { _, e -> pinch.onTouchEvent(e); if (!pinch.isInProgress) finger.onTouchEvent(e); true }
    }
}

/** Small helpers for the touch layout. */
object Touch {
    /** A floating row of buttons with the icon above the label, which always fits the width of a phone. */
    fun bar(ctx: Context, acts: List<Act>): LinearLayout = LinearLayout(ctx).apply {
        setBackgroundResource(R.drawable.glass_bar)
        val p = Ui.dp(ctx, 5); setPadding(p, p, p, p)
        acts.forEach { a -> addView(RailButton(ctx, a.icon, a.label).apply { setOnClickListener { a.run() } }, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(Ui.dp(ctx, 2), 0, Ui.dp(ctx, 2), 0) }) }
    }

    /** Keeps [bar] at the bottom of [area], as wide as the screen allows but at most [mostDp], also after the phone is turned. */
    fun dock(area: android.widget.FrameLayout, bar: View, mostDp: Int, bottomDp: Int) {
        val ctx = area.context; val edge = Ui.dp(ctx, 10)
        fun fit(w: Int) = minOf(w - 2 * edge, Ui.dp(ctx, mostDp))
        area.addView(bar, android.widget.FrameLayout.LayoutParams(fit(ctx.resources.displayMetrics.widthPixels), -2, android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL).apply { bottomMargin = Ui.dp(ctx, bottomDp) })
        area.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            val w = fit(r - l)
            if (w > 0 && bar.layoutParams.width != w) area.post { bar.layoutParams = bar.layoutParams.apply { width = w } }
        }
    }

    /** Hides the phone's status and navigation bars while a picture or video fills the screen; a swipe from the edge shows them. */
    @Suppress("DEPRECATION")
    fun immersive(a: Activity) {
        if (Device.isTv(a)) return
        a.window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }
}

/**
 * Puts buttons in rows from left to right and starts a new row when one is full, so that on a phone every button is
 * visible at once. Full rows are stretched to the edge, which keeps the block tidy.
 */
class Flow(ctx: Context) : android.view.ViewGroup(ctx) {
    private val gap = Ui.dp(ctx, 6)

    /** Splits the visible children into rows that fit [room]. */
    private fun rows(room: Int): List<List<View>> {
        val out = ArrayList<ArrayList<View>>(); var used = 0
        for (i in 0 until childCount) {
            val v = getChildAt(i); if (v.visibility == GONE) continue
            if (out.isEmpty() || used + gap + v.measuredWidth > room) { out.add(ArrayList()); used = v.measuredWidth } else used += gap + v.measuredWidth
            out.last().add(v)
        }
        return out
    }

    /** Measures the buttons at their natural size; the height is that of all rows together. */
    override fun onMeasure(w: Int, h: Int) {
        val free = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        for (i in 0 until childCount) getChildAt(i).measure(free, free)
        val wide = MeasureSpec.getSize(w); val r = rows(wide - paddingLeft - paddingRight)
        setMeasuredDimension(wide, paddingTop + paddingBottom + r.sumOf { row -> row.maxOf { it.measuredHeight } } + gap * (r.size - 1).coerceAtLeast(0))
    }

    /** Places the rows. A last row with only a few buttons keeps its natural width. */
    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val room = r - l - paddingLeft - paddingRight; val all = rows(room); var y = paddingTop
        for (row in all) {
            val left = room - row.sumOf { it.measuredWidth } - gap * (row.size - 1); val high = row.maxOf { it.measuredHeight }
            val more = if (row !== all.last() || left < room / 4) left / row.size else 0
            var x = paddingLeft
            for (v in row) {
                val w = v.measuredWidth + more
                v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(high, MeasureSpec.EXACTLY))
                v.layout(x, y, x + w, y + high); x += w + gap
            }
            y += high + gap
        }
    }
}

/** The preview and facts shown above a file's or an app's actions on a phone, where there is no details panel. */
class FactCard(private val ctx: Context) : LinearLayout(ctx) {
    private val image = ImageView(ctx)
    private val facts = android.widget.TextView(ctx)

    init {
        gravity = android.view.Gravity.CENTER_VERTICAL
        setPadding(Ui.dp(ctx, 8), 0, Ui.dp(ctx, 8), Ui.dp(ctx, 10))
        image.setBackgroundResource(R.drawable.panel_well); image.clipToOutline = true
        addView(image, LayoutParams(Ui.dp(ctx, 84), Ui.dp(ctx, 84)).apply { rightMargin = Ui.dp(ctx, 14) })
        facts.apply { textSize = 12.5f; setLineSpacing(Ui.dp(ctx, 3).toFloat(), 1f); maxLines = 6; ellipsize = android.text.TextUtils.TruncateAt.END; setTextColor(ctx.tint(R.color.text_dim)) }
        addView(facts, LayoutParams(0, -2, 1f))
    }

    /** Shows an icon with space around it. */
    fun icon(d: android.graphics.drawable.Drawable?, tintColor: Int? = null) {
        val v = Ui.dp(ctx, 18); image.setPadding(v, v, v, v); image.scaleType = ImageView.ScaleType.FIT_CENTER
        image.imageTintList = tintColor?.let { android.content.res.ColorStateList.valueOf(it) }; image.setImageDrawable(d)
    }

    /** Shows a real picture that fills the square. */
    fun picture(b: android.graphics.Bitmap) { image.setPadding(0, 0, 0, 0); image.scaleType = ImageView.ScaleType.CENTER_CROP; image.imageTintList = null; image.setImageBitmap(b) }

    /** Sets the lines next to the picture. */
    fun text(lines: List<String>) { facts.text = lines.filter { it.isNotBlank() }.joinToString("\n") }
}
