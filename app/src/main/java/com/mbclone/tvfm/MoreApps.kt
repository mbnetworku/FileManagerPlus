package com.mbclone.tvfm

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.mbclone.tvfm.remote.Http
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The other free apps by the same maker, listed at the end of Settings.
 * Nothing is downloaded by itself. The user picks an app, its newest file comes from that app's public GitHub page,
 * the file's name and signing certificate are checked, and Android's own installer asks before anything is installed.
 */
object MoreApps {
    private const val OWNER = "https://github.com/mbnetworku/"
    private const val HOME_APP = "com.mb.appletvlauncher"
    private const val AIRPLAY_APP = "com.mb.airplayreceiver"
    private const val HOME_CERT = "af66ad5a3d3efe4f1d5d34395295569be49ff049ef2b89d3bf006935b9db3318"
    private const val CHECK_EVERY_MS = 5L * 60 * 1000

    /** One app of the list. [cert] is the SHA-256 of the certificate its public files are signed with, [file] names the file for this device. */
    class App(val pkg: String, val name: String, val about: String, val icon: Int, val repo: String,
              val minSdk: Int, val minAndroid: String, val cert: String, val file: () -> String)

    private enum class State { GET, UPDATE, INSTALLED, TOO_OLD, PART_OF_HOME }

    val ALL = listOf(
        App("com.younew.tv", "YouTV Plus", "YouTube on your TV, made simple. No account needed.", R.drawable.more_youtv,
            "YouNew", 21, "5.0", "f1a8be92252fa84d70671b85b8c2ccb93998bdce7bed821a7801604eb11e9ebe") { youTvFile() },
        App("com.musicplayer.lite", "Music Player", "A small, fast player for the songs on this device or a USB drive. No ads.", R.drawable.more_music,
            "MusicPlayer", 26, "8.0", "d7313d2baf2716058ee5da85b7adaab8d7313f65343e80ab127e612ca9fb9157") { "MusicPlayer.apk" },
        App(HOME_APP, "Apple TV Home", "A clean home screen for your TV, with AirPlay built in.", R.drawable.more_home,
            "Apple-TV-launcher", 21, "5.0", HOME_CERT) { if (Build.VERSION.SDK_INT >= 29) "AppleTVHome.apk" else "AppleTVHome-Legacy.apk" },
        App(AIRPLAY_APP, "AirPlay TV", "Shows the screen of your iPhone, iPad or Mac on the TV.", R.drawable.more_airplay,
            "Apple-TV-launcher", 21, "5.0", HOME_CERT) { "AirPlayTV.apk" }
    )

    private val main = Handler(Looper.getMainLooper())
    private val latest = ConcurrentHashMap<String, String>()      // newest public version of each app, see refresh()
    private var checkedAt = 0L

    /** Picks the YouTV Plus file for this processor. It is about half the size of the file for all processors. */
    private fun youTvFile() = when (Build.SUPPORTED_ABIS.firstOrNull()) {
        "arm64-v8a" -> "YouTvPlus-arm64-v8a.apk"
        "armeabi-v7a" -> "YouTvPlus-armeabi-v7a.apk"
        else -> "YouTvPlus.apk"
    }

    // ---- what a row shows ----

    /** The picture of an app with rounded corners. It ships with this app, so it also shows for apps that are not installed. */
    fun picture(ctx: Context, a: App): Drawable? {
        val src = ContextCompat.getDrawable(ctx, a.icon) ?: return null
        val size = Ui.dp(ctx, 48)
        val full = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        src.setBounds(0, 0, size, size); src.draw(Canvas(full))
        val round = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(full, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        Canvas(round).drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), size * 0.23f, size * 0.23f, paint)
        return BitmapDrawable(ctx.resources, round)
    }

    /** Version of an installed app without endings like "-legacy", or null when it is not installed. */
    private fun version(ctx: Context, pkg: String): String? =
        try { (ctx.packageManager.getPackageInfo(pkg, 0).versionName ?: "").substringBefore('-') } catch (_: PackageManager.NameNotFoundException) { null }

    /** SHA-256 of the certificate that signed a package, in small hex letters. */
    @Suppress("DEPRECATION")
    private fun certOf(info: PackageInfo?): String? = info?.signatures?.firstOrNull()?.let { s ->
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** False for a private test copy: Android would refuse the public file over it, so no update is offered. */
    @Suppress("DEPRECATION")
    private fun hasPublicKey(ctx: Context, a: App) =
        try { certOf(ctx.packageManager.getPackageInfo(a.pkg, PackageManager.GET_SIGNATURES)) == a.cert } catch (_: PackageManager.NameNotFoundException) { false }

    /** What can be done with an app on this device now. */
    private fun state(ctx: Context, a: App): State {
        val have = version(ctx, a.pkg) ?: return when {
            Build.VERSION.SDK_INT < a.minSdk -> State.TOO_OLD
            // The home screen app has AirPlay inside. Two receivers on one TV would show up twice on the phone.
            a.pkg == AIRPLAY_APP && version(ctx, HOME_APP) != null -> State.PART_OF_HOME
            else -> State.GET
        }
        val newest = latest[a.pkg]
        return if (newest != null && Updater.isNewer(newest, have) && hasPublicKey(ctx, a)) State.UPDATE else State.INSTALLED
    }

    /** The short text at the end of an app's row. */
    fun word(ctx: Context, a: App): String = when (state(ctx, a)) {
        State.GET -> "Download"
        State.UPDATE -> "Update to ${latest[a.pkg]}"
        State.INSTALLED -> "Installed"
        State.TOO_OLD -> "Needs Android ${a.minAndroid}"
        State.PART_OF_HOME -> "Built in"
    }

    /** Looks up the newest public version of the installed apps, at most every 5 minutes. [changed] runs on the main thread when a version was learned. */
    fun refresh(ctx: Context, changed: () -> Unit) {
        val now = SystemClock.elapsedRealtime()
        if (checkedAt > 0 && now - checkedAt < CHECK_EVERY_MS) return
        checkedAt = now
        val installed = ALL.filter { version(ctx, it.pkg) != null }
        Thread {
            var found = false
            for (a in installed) {
                val v = newestVersion(a) ?: continue
                if (latest.put(a.pkg, v) != v) found = true
            }
            if (found) main.post(changed)
        }.start()
    }

    /** ".../releases/latest" answers with a redirect to ".../releases/tag/v1.2.3": this address holds the version. */
    private fun newestVersion(a: App): String? = try {
        val client = Http.client.newBuilder().followRedirects(false).followSslRedirects(false).build()
        client.newCall(Request.Builder().url("$OWNER${a.repo}/releases/latest").head().build()).execute().use { r ->
            r.header("Location")?.substringAfter("/tag/", "")?.trimStart('v', 'V')?.ifBlank { null }
        }
    } catch (_: Throwable) { null }

    // ---- press, download, install ----

    /** OK or a tap on an app: offers what fits (download, update, open or uninstall). */
    fun press(act: Activity, a: App) {
        val box = AlertDialog.Builder(act, R.style.DialogTheme).setTitle(a.name)
        when (state(act, a)) {
            State.GET -> box.setMessage("${a.about}\n\nFree. Android asks you before it is installed.")
                .setPositiveButton("Download") { _, _ -> download(act, a) }.setNegativeButton("Close", null)
            State.UPDATE, State.INSTALLED -> { installedMenu(act, a); return }
            State.TOO_OLD -> box.setMessage("${a.name} needs Android ${a.minAndroid} or newer.").setPositiveButton("OK", null)
            State.PART_OF_HOME -> box.setMessage("AirPlay is already part of Apple TV Home. You do not need the separate app.").setPositiveButton("OK", null)
        }
        box.showTv()
    }

    /** The menu of an app that is installed: Open, Update when there is one, and Uninstall. */
    private fun installedMenu(act: Activity, a: App) {
        val acts = arrayListOf(Act("Open", R.drawable.ic_open) { open(act, a) })
        if (state(act, a) == State.UPDATE) acts.add(0, Act("Update to ${latest[a.pkg]}", R.drawable.ic_download) { download(act, a) })
        // Android shows its own question first, so nothing is removed without the user's yes.
        acts.add(Act("Uninstall", R.drawable.ic_delete, danger = true) { AppTools.open(act, Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.pkg}"))) })
        Ui.menu(act, "${a.name} ${version(act, a.pkg)}", acts)
    }

    /** Starts an installed app. */
    private fun open(act: Activity, a: App) {
        val pm = act.packageManager
        val i = pm.getLeanbackLaunchIntentForPackage(a.pkg) ?: pm.getLaunchIntentForPackage(a.pkg)
        try { act.startActivity(i!!) } catch (_: Throwable) { Util.toast(act, "Could not open ${a.name}") }
    }

    /** Downloads the newest file with a progress window, checks it and opens Android's installer. */
    private fun download(act: Activity, a: App) {
        // Android 8+ must allow this app to install packages first. Asked before the download, not after it.
        if (Build.VERSION.SDK_INT >= 26 && !act.packageManager.canRequestPackageInstalls()) {
            Util.toast(act, "Allow File Manager Plus to install apps, then choose ${a.name} again")
            try { act.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${act.packageName}"))) } catch (_: Throwable) { }
            return
        }
        val stop = AtomicBoolean()
        val busy = Busy(act, "Downloading ${a.name}") { stop.set(true) }
        busy.say("From ${a.name}'s own page on GitHub")
        Thread {
            val dir = File(act.cacheDir, "more-apps")
            val out = File(dir, a.file())
            try {
                dir.mkdirs(); dir.listFiles()?.forEach { it.delete() }
                Http.run(Request.Builder().url("$OWNER${a.repo}/releases/latest/download/${a.file()}").build()).use { r ->
                    val total = r.body!!.contentLength()
                    var done = 0L
                    r.body!!.byteStream().use { inp -> out.outputStream().use { os ->
                        val buf = ByteArray(64 * 1024)
                        while (!stop.get()) {
                            val n = inp.read(buf); if (n < 0) break
                            os.write(buf, 0, n); done += n
                            if (total > 0) busy.progress(done, total)
                        }
                    } }
                }
                val good = !stop.get() && isGenuine(act, a, out)
                if (!good) out.delete()
                act.runOnUiThread {
                    busy.close()
                    if (good) Util.open(act, out)                        // opens the system installer
                    else if (!stop.get()) Util.toast(act, "The file for ${a.name} did not pass the check, so it was not installed")
                }
            } catch (e: Throwable) {
                out.delete()
                act.runOnUiThread { busy.close(); if (!stop.get()) Util.toast(act, "Could not download ${a.name}: ${e.message ?: e.javaClass.simpleName}") }
            }
        }.start()
    }

    /** True only when the file is the expected app, signed with the maker's own certificate. */
    @Suppress("DEPRECATION")
    private fun isGenuine(ctx: Context, a: App, f: File): Boolean {
        val info = ctx.packageManager.getPackageArchiveInfo(f.path, PackageManager.GET_SIGNATURES)
        return info?.packageName == a.pkg && certOf(info) == a.cert
    }
}
