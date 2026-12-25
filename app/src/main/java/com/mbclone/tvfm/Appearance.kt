package com.mbclone.tvfm

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate

/** Applies the saved appearance before any file browser or viewer creates its views. */
class MbFilesApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Appearance.apply(this)
        Device.follow(this)
    }
}

/** The app's colours. White frosted glass is the one standard look; dark is only used when it is chosen in Settings. */
object Appearance {
    private const val KEY = "appearance"
    const val LIGHT = "light"
    const val DARK = "dark"

    /** The chosen look. Anything but "dark" (also the old "same as device" choice) means the standard one. */
    fun current(ctx: Context): String =
        if (ctx.getSharedPreferences("main", Context.MODE_PRIVATE).getString(KEY, LIGHT) == DARK) DARK else LIGHT

    /** Puts the chosen look into effect. */
    fun apply(ctx: Context) {
        AppCompatDelegate.setDefaultNightMode(if (current(ctx) == DARK) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO)
    }

    /** Saves a look and shows it at once. */
    fun choose(ctx: Context, value: String) {
        ctx.getSharedPreferences("main", Context.MODE_PRIVATE).edit().putString(KEY, value).apply()
        // AppCompat recreates the screen so every view and dialog picks up the new palette.
        apply(ctx)
    }
}
