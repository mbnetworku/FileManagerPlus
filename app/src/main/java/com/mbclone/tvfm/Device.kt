package com.mbclone.tvfm

import android.app.Activity
import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.util.WeakHashMap

/**
 * Decides whether the app shows its TV layout (remote control) or its touch layout (phone and tablet).
 * It finds out by itself; the choice in Settings wins when the device does not tell the truth about what it is.
 */
object Device {
    const val AUTO = "auto"
    const val TV = "tv"
    const val TOUCH = "touch"
    private const val KEY = "device"
    private var detected: Boolean? = null

    /** What is chosen in Settings: automatic, TV, or phone and tablet. */
    fun choice(ctx: Context): String = ctx.getSharedPreferences("main", Context.MODE_PRIVATE).getString(KEY, AUTO).let { if (it == TV || it == TOUCH) it else AUTO }

    /** Saves the choice. Open screens rebuild themselves, see [follow]. */
    fun choose(ctx: Context, value: String) { ctx.getSharedPreferences("main", Context.MODE_PRIVATE).edit().putString(KEY, value).apply() }

    /** True when the TV layout should be used. */
    fun isTv(ctx: Context): Boolean = when (choice(ctx)) { TV -> true; TOUCH -> false; else -> looksLikeTv(ctx) }

    /** What this device seems to be. Reading it takes a moment, so the answer is kept. */
    fun looksLikeTv(ctx: Context): Boolean = detected ?: detect(ctx.applicationContext).also { detected = it }

    /** Collects the signs that tell a TV from a phone. */
    private fun detect(ctx: Context): Boolean {
        val pm = ctx.packageManager
        val mode = (ctx.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType
        // A TV box always runs from the mains, so it reports no battery, even when it calls itself a tablet.
        val battery = try { ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.getBooleanExtra(BatteryManager.EXTRA_PRESENT, true) } catch (_: Throwable) { null } ?: true
        return judge(mode == Configuration.UI_MODE_TYPE_TELEVISION,
            listOf(PackageManager.FEATURE_LEANBACK, "android.hardware.type.television", "amazon.hardware.fire_tv").any { pm.hasSystemFeature(it) },
            pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN), battery, pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY))
    }

    /** The rule itself, kept apart from Android so that it can be tested. */
    fun judge(tvMode: Boolean, tvFeature: Boolean, touchscreen: Boolean, battery: Boolean, telephone: Boolean): Boolean =
        tvMode || tvFeature || !touchscreen || (!battery && !telephone)

    /** The word for this device in messages: TV, tablet or phone. */
    fun word(ctx: Context): String = if (isTv(ctx)) "TV" else if (ctx.resources.configuration.smallestScreenWidthDp >= 600) "tablet" else "phone"

    /**
     * Keeps every screen in step with the setting. A screen that was built for the other layout is built again when
     * it comes back to the front, and the TV layout, which needs width, is shown sideways on a phone.
     */
    fun follow(app: Application) = app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        private val builtForTv = WeakHashMap<Activity, Boolean>()
        override fun onActivityCreated(a: Activity, b: Bundle?) {
            val tv = isTv(a); builtForTv[a] = tv
            if (tv && !looksLikeTv(a)) a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else if (a.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE) a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        override fun onActivityResumed(a: Activity) {
            if (builtForTv[a] != null && builtForTv[a] != isTv(a)) Handler(Looper.getMainLooper()).post { if (!a.isFinishing && !a.isDestroyed) a.recreate() }
        }
        override fun onActivityStarted(a: Activity) {}
        override fun onActivityPaused(a: Activity) {}
        override fun onActivityStopped(a: Activity) {}
        override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        override fun onActivityDestroyed(a: Activity) { builtForTv.remove(a) }
    })
}

/** Picks the text that fits how this device is used: with a remote control, or by touch. */
fun Context.byInput(remote: String, touch: String): String = if (Device.isTv(this)) remote else touch
