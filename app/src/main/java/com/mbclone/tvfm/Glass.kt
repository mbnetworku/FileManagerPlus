package com.mbclone.tvfm

import android.animation.ObjectAnimator
import android.animation.StateListAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.view.View
import java.util.WeakHashMap

/**
 * The Liquid Glass look, built to stay smooth on a TV box.
 *
 * Blurring live content under every panel is too slow for most boxes. Instead the backdrop is already soft (it is
 * painted once at a tiny size and stretched), so see-through panels over it look frosted at no extra cost. Real blur
 * is only used behind menus and dialogs, where the picture stands still.
 */
object Glass {
    /** True while the app uses its dark colours. */
    fun dark(ctx: Context) = ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    private var cached: Pair<Boolean, Bitmap>? = null

    /** The soft colour field behind every screen. */
    fun backdrop(ctx: Context): Drawable {
        val dark = dark(ctx)
        val bmp = cached?.takeIf { it.first == dark }?.second ?: paintBackdrop(dark).also { cached = dark to it }
        return object : Drawable() {
            private val p = Paint(Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
            override fun draw(c: Canvas) { c.drawBitmap(bmp, null, bounds, p) }
            override fun setAlpha(a: Int) { p.alpha = a }
            override fun setColorFilter(f: ColorFilter?) { p.colorFilter = f }
            @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.OPAQUE
        }
    }

    /** Paints the colour field once: large, soft lights of different colours on a plain base. */
    private fun paintBackdrop(dark: Boolean): Bitmap {
        val w = 320; val h = 180
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawColor(if (dark) 0xFF070B14.toInt() else 0xFFF4F6F9.toInt())
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        /** Adds one light; x, y and the radius are fractions of the picture. */
        fun light(x: Float, y: Float, r: Float, color: Long) {
            val rgb = color.toInt()
            p.shader = RadialGradient(x * w, y * h, r * w, rgb, rgb and 0x00FFFFFF, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        }
        if (dark) {
            light(0.05f, 0.10f, 0.50f, 0xE01B4FA8); light(0.95f, 0.05f, 0.45f, 0xC02B5379); light(0.55f, 1.05f, 0.50f, 0xC00C6B7E)
            light(1.00f, 0.95f, 0.38f, 0xA02F5268); light(0.02f, 1.00f, 0.36f, 0x90185E94)
        } else {
            // Soft silver, a little cooler in two corners and white left in the middle, so the glass stands out.
            light(0.03f, 0.05f, 0.52f, 0xE6AFC1D3); light(0.97f, 0.03f, 0.42f, 0xCCC9D4DE); light(0.52f, 1.08f, 0.48f, 0xB3C3CFDA)
            light(1.00f, 0.98f, 0.44f, 0xD9AEBFD0); light(0.02f, 1.00f, 0.38f, 0xCCD0D8E0)
        }
        return b
    }

    private var tile: Bitmap? = null

    /** A small tile of fine speckles. Laid thinly over the panels, it gives the matt surface of frosted glass. */
    private fun grainTile(): Bitmap = tile ?: run {
        val n = 128; val rnd = java.util.Random(7)
        Bitmap.createBitmap(IntArray(n * n) { val v = rnd.nextInt(256); 0xFF shl 24 or (v shl 16) or (v shl 8) or v }, n, n, Bitmap.Config.ARGB_8888).also { tile = it }
    }

    /** A sheet of glass: light at the top, clearer below, with an edge that catches the light in two corners. */
    fun panel(ctx: Context, radiusDp: Int): Drawable = Sheet(ctx.resources.displayMetrics.density, radiusDp, dark(ctx))

    private class Sheet(private val d: Float, radiusDp: Int, private val dark: Boolean) : Drawable() {
        private val radius = radiusDp * d
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val gloss = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.2f * d }
        private val inner = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * d }
        private val grain = Paint().apply { shader = android.graphics.BitmapShader(grainTile(), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT); alpha = if (dark) 16 else 9 }
        private val r = RectF()

        /** Builds the gradients whenever the panel's size changes. */
        override fun onBoundsChange(b: Rect) {
            val l = b.left.toFloat(); val t = b.top.toFloat(); val rt = b.right.toFloat(); val bt = b.bottom.toFloat()
            if (b.isEmpty) return
            fill.shader = LinearGradient(0f, t, 0f, bt, if (dark) intArrayOf(0x33FFFFFF, 0x1CFFFFFF, 0x14FFFFFF) else intArrayOf(0xEBFFFFFF.toInt(), 0xD1FFFFFF.toInt(), 0xC4FFFFFF.toInt()), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
            // A faint sheen across the top, as if a lamp stood above the glass.
            gloss.shader = LinearGradient(0f, t, 0f, t + minOf(bt - t, 60 * d), if (dark) 0x1FFFFFFF else 0x59FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
            // The edge is bright at the top left and bottom right and nearly disappears between them.
            val hi = if (dark) 0x99FFFFFF.toInt() else 0xFFFFFFFF.toInt(); val lo = if (dark) 0x14FFFFFF else 0x2E4A6480
            rim.shader = LinearGradient(l, t, rt, bt, intArrayOf(hi, lo, lo, if (dark) 0x66FFFFFF else 0xE6FFFFFF.toInt()), floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP)
            inner.shader = LinearGradient(0f, t, 0f, bt, if (dark) 0x14FFFFFF else 0x40FFFFFF, if (dark) 0x33000000 else 0x1A2E4A66, Shader.TileMode.CLAMP)
        }

        /** Draws the glass from back to front: body, sheen, frost, thickness of the edge, and the bright rim. */
        override fun draw(c: Canvas) {
            r.set(bounds)
            c.drawRoundRect(r, radius, radius, fill)
            c.drawRoundRect(r, radius, radius, gloss)
            c.drawRoundRect(r, radius, radius, grain)
            val i = 1.8f * d; r.inset(i, i); c.drawRoundRect(r, radius - i, radius - i, inner)
            r.set(bounds); r.inset(0.6f * d, 0.6f * d); c.drawRoundRect(r, radius, radius, rim)
        }
        override fun getOutline(o: Outline) { o.setRoundRect(bounds, radius); o.alpha = 0f }     // rounded clipping, no hard shadow
        override fun setAlpha(a: Int) {}
        override fun setColorFilter(f: ColorFilter?) {}
        @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
    }

    /** Makes a view rise and glow while it has the remote's cursor. */
    fun lift(v: View, scale: Float) {
        val z = 10 * v.resources.displayMetrics.density
        /** One step of the animation, towards the raised or the resting position. */
        fun to(s: Float, tz: Float) = android.animation.AnimatorSet().apply {
            duration = 130
            playTogether(ObjectAnimator.ofFloat(v, "scaleX", s), ObjectAnimator.ofFloat(v, "scaleY", s), ObjectAnimator.ofFloat(v, "translationZ", tz))
        }
        v.stateListAnimator = StateListAnimator().apply {
            addState(intArrayOf(android.R.attr.state_focused), to(scale, z))
            addState(intArrayOf(), to(1f, 0f))
        }
        if (Build.VERSION.SDK_INT >= 28) {
            val glow = if (dark(v.context)) 0xFF9CCBFF.toInt() else 0xFF0A62D6.toInt()
            v.outlineSpotShadowColor = glow; v.outlineAmbientShadowColor = glow
        }
    }

    // ---------- Real blur behind dialogs ----------

    private val open = WeakHashMap<View, Int>()

    /** Finds the screen a dialog belongs to. */
    private fun activityOf(c: Context?): Activity? { var x = c; while (x is ContextWrapper) { if (x is Activity) return x; x = x.baseContext }; return null }

    /** Blurs the screen behind [d] until it closes. Needs Android 12; older versions keep the more solid dialog colour. */
    fun frost(d: Dialog) {
        if (Build.VERSION.SDK_INT < 31) return
        val content = activityOf(d.context)?.findViewById<View>(android.R.id.content) ?: return
        val deco = d.window?.decorView ?: return
        // The blur already separates the dialog from the screen, so only a little darkening is needed.
        d.window?.setDimAmount(if (dark(content.context)) 0.45f else 0.08f)
        count(content, 1)
        deco.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {}
            override fun onViewDetachedFromWindow(v: View) { count(content, -1); v.removeOnAttachStateChangeListener(this) }
        })
    }

    /** Keeps count of open dialogs per screen, so closing one of two does not remove the blur too early. */
    private fun count(v: View, by: Int) {
        if (Build.VERSION.SDK_INT < 31) return
        val n = ((open[v] ?: 0) + by).coerceAtLeast(0); open[v] = n
        val px = 14 * v.resources.displayMetrics.density
        v.setRenderEffect(if (n > 0) RenderEffect.createBlurEffect(px, px, Shader.TileMode.CLAMP) else null)
    }
}
