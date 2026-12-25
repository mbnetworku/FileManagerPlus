package com.mbclone.tvfm

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.appcompat.app.AlertDialog
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.Executors
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** The jobs behind the Apps screen: saving an app's installer, and switching apps off or on. */
object AppTools {
    const val FOLDER = "Extracted Apps"
    private val bg = Executors.newSingleThreadExecutor()

    // =====================================================================================
    // Extracting
    // =====================================================================================

    /** Every APK that makes up an installed app: the main one, plus the parts of a "split" app. */
    fun apks(a: ApplicationInfo): List<File> = listOf(File(a.sourceDir)) + (a.splitSourceDirs?.map { File(it) } ?: emptyList())

    /** Total size of an app's installer files. */
    fun size(a: ApplicationInfo): Long = apks(a).sumOf { it.length() }

    /** A file name every drive accepts, such as "VLC_3.6.0". */
    fun fileName(label: String, version: String?): String {
        val v = version?.takeIf { it.isNotBlank() } ?: "app"
        return "${label}_$v".replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").replace(Regex("\\s+"), " ").trim().trimEnd('.').take(100)
    }

    /**
     * Saves an app into [dir]. A normal app becomes one .apk. A split app becomes one .apks file holding all of its
     * parts, because its main APK alone would not install. The result is checked before it is reported as done.
     */
    fun extract(ctx: Context, p: PackageInfo, label: String, dir: File, progress: (String, Long, Long) -> Unit, cancelled: () -> Boolean): File {
        val parts = apks(p.applicationInfo)
        val total = parts.sumOf { it.length() }
        if (!Fs.mkdirs(ctx, dir)) throw IOException("Cannot create the folder ${dir.name}")
        if (total + 5L * 1024 * 1024 > Ops.freeSpace(dir)) throw IOException("No space: needs ${Util.size(total)}")
        val out = Ops.uniqueName(dir, fileName(label, p.versionName) + if (parts.size > 1) ".apks" else ".apk", false)
        val buf = ByteArray(256 * 1024)
        var done = 0L
        /** Copies one part into [o], reporting progress and stopping if the user cancelled. */
        fun pour(f: File, o: java.io.OutputStream) = FileInputStream(f).use { i ->
            while (true) {
                if (cancelled()) throw CancelledException()
                val n = i.read(buf); if (n < 0) break
                o.write(buf, 0, n); done += n; progress(f.name, done, total)
            }
        }
        var ok = false
        try {
            Fs.openOut(ctx, out).buffered(256 * 1024).use { o ->
                if (parts.size == 1) pour(parts[0], o)
                else ZipOutputStream(o).use { z ->
                    z.setLevel(Deflater.NO_COMPRESSION)          // APKs are already compressed
                    parts.forEach { f -> z.putNextEntry(ZipEntry(f.name)); pour(f, z); z.closeEntry() }
                }
            }
            verify(ctx, out, parts, p.packageName)
            ok = true
        } finally { if (!ok) Fs.delete(ctx, out) }                // never leave a broken installer behind
        android.media.MediaScannerConnection.scanFile(ctx, arrayOf(out.path), null, null)
        return out
    }

    /** Makes sure the saved file is complete: same sizes, all parts present, and readable as the same app. */
    private fun verify(ctx: Context, out: File, parts: List<File>, pkg: String) {
        if (parts.size == 1) {
            if (out.length() != parts[0].length()) throw IOException("The saved file is incomplete")
            val got = ctx.packageManager.getPackageArchiveInfo(out.path, 0)?.packageName
            if (got != null && got != pkg) throw IOException("The saved file is not the right app")
        } else ZipFile(out).use { z ->
            parts.forEach { if (z.getEntry(it.name)?.size != it.length()) throw IOException("Part ${it.name} is incomplete") }
        }
    }

    /** Where extracted apps go on each drive. */
    fun targets(ctx: Context): List<Pair<String, File>> = Volumes.list(ctx).map { v ->
        if (v.removable) v.label to File(v.root, FOLDER)
        else "Internal storage (Download)" to File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER)
    }

    /** The whole Extract action: choose a drive when there is more than one, copy with progress, then show the result. */
    fun extractWithUi(act: Activity, p: PackageInfo, label: String) {
        val places = targets(act)
        if (places.size == 1) { startExtract(act, p, label, places[0].second); return }
        AlertDialog.Builder(act, R.style.DialogTheme).setTitle("Save $label to")
            .setItems(places.map { (name, dir) -> "$name  ·  ${Util.size(Ops.freeSpace(dir))} free" }.toTypedArray()) { _, i -> startExtract(act, p, label, places[i].second) }
            .showTv()
    }

    /** Runs the copy in the background behind a progress window. */
    private fun startExtract(act: Activity, p: PackageInfo, label: String, dir: File) {
        var stop = false
        val busy = Busy(act, "Extracting $label") { stop = true }
        bg.execute {
            val result = try { Result.success(extract(act.applicationContext, p, label, dir, { n, d, t -> busy.say(n); busy.progress(d, t) }, { stop })) }
                         catch (e: Throwable) { Result.failure(e) }
            act.runOnUiThread {
                busy.close()
                if (act.isDestroyed) return@runOnUiThread
                result.onSuccess { f ->
                    AlertDialog.Builder(act, R.style.DialogTheme).setTitle("$label saved")
                        .setMessage("${f.name}\n${Util.size(f.length())}\n\n${f.parent}" +
                            if (f.extension == "apks") "\n\nThis app is made of several parts, so they were saved together. Open the file in File Manager Plus to install it." else "")
                        .setPositiveButton("Done", null)
                        .setNegativeButton("Open folder") { _, _ -> openFolder(act, f) }.showTv()
                }.onFailure { e ->
                    if (e is CancelledException) Util.toast(act, "Cancelled")
                    else problem(act, "Could not extract $label", Ops.explain(e))
                }
            }
        }
    }

    /** Goes back to the file browser with the saved file under the cursor. */
    private fun openFolder(act: Activity, f: File) {
        act.startActivity(Intent(act, MainActivity::class.java).putExtra("dir", f.parent).putExtra("focus", f.name)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    // =====================================================================================
    // Disable / enable
    // =====================================================================================

    /** Parts of Android that the device needs to start, show its settings or install apps. Never offered for disabling. */
    private val core = setOf("android", "com.android.systemui", "com.android.settings", "com.android.tv.settings", "com.android.shell",
        "com.android.phone", "com.android.bluetooth", "com.android.externalstorage", "com.android.packageinstaller",
        "com.google.android.packageinstaller", "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        "com.android.networkstack", "com.google.android.networkstack", "com.android.keychain", "com.android.location.fused",
        "com.google.android.ext.services", "com.android.webview", "com.google.android.webview", "com.google.android.tv.remote.service",
        // Phones: calls and texts, and the security parts that some makers' phones refuse to start without.
        "com.android.server.telecom", "com.android.mms.service", "com.android.nfc", "com.android.se", "com.miui.securitycenter", "com.miui.securityadd",
        "com.lbe.security.miui", "com.xiaomi.finddevice", "com.samsung.android.knox.containercore")

    /** Explains why an app must stay on, or returns null when it may be disabled. */
    fun whyProtected(ctx: Context, a: ApplicationInfo): String? {
        val pkg = a.packageName
        if (pkg == ctx.packageName) return "This is File Manager Plus itself."
        val home = ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
        if (home?.activityInfo?.packageName == pkg) return "This is your home screen. Switch to another home app first."
        val keyboard = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
        if (keyboard == pkg) return "This is the keyboard you are using. Choose another keyboard first."
        if (pkg in core || pkg.startsWith("com.android.providers.") && pkg != "com.android.providers.calendar") return "Android needs this app to work."
        return null
    }

    /** The whole Disable/Enable action, including the warning, the one-time approval and the result. */
    fun setEnabledWithUi(act: Activity, p: PackageInfo, label: String, enable: Boolean, done: () -> Unit) {
        if (enable) { change(act, p.packageName, label, true, done); return }
        whyProtected(act, p.applicationInfo)?.let { problem(act, "$label must stay on", it); return }
        val system = p.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0
        AlertDialog.Builder(act, R.style.DialogTheme).setTitle("Disable $label?")
            .setMessage("It stops running and disappears from the home screen. Its data stays, and you can enable it here again at any time." +
                if (system) "\n\nThis app came with the ${Device.word(act)}. If something stops working afterwards, enable it again." else "")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Disable") { _, _ -> change(act, p.packageName, label, false, done) }.showTv(careful = system)
    }

    /** Switches one app on or off, then reads its real state back so the message is always true. */
    private fun change(act: Activity, pkg: String, label: String, enable: Boolean, done: () -> Unit) {
        if (!Regex("[A-Za-z0-9._]+").matches(pkg)) return          // only a real package name may reach the shell
        val user = android.os.Process.myUid() / 100_000
        val cmd = if (enable) "pm enable --user $user $pkg" else "pm disable-user --user $user $pkg"
        control(act, cmd, "${if (enable) "Enabling" else "Disabling"} $label", pkg) { answer ->
            val now = try { act.packageManager.getApplicationInfo(pkg, 0).enabled } catch (_: Throwable) { !enable }
            if (now == enable) Util.toast(act, if (enable) "$label is on again" else "$label is disabled")
            else problem(act, "$label was not changed", "Android answered:\n${answer.lines().firstOrNull { it.isNotBlank() } ?: "nothing"}".take(300))
            done()
        }
    }

    /** True once Android has approved this app for device control. */
    fun approved(ctx: Context) = ctx.getSharedPreferences("main", Context.MODE_PRIVATE).getBoolean("control", false)

    /** Remembers whether Android has approved this app. */
    fun setApproved(ctx: Context, v: Boolean) = ctx.getSharedPreferences("main", Context.MODE_PRIVATE).edit().putBoolean("control", v).apply()

    /**
     * Runs [cmd] with the device's own debugging shell. The first time it explains what is about to happen, because
     * Android then asks the user for permission.
     */
    fun control(act: Activity, cmd: String, title: String, pkg: String? = null, ok: (String) -> Unit) {
        if (approved(act)) { runControl(act, cmd, title, pkg, ok); return }
        AlertDialog.Builder(act, R.style.DialogTheme).setTitle("One-time permission")
            .setMessage("Android only lets its own debugging service switch apps off or on.\n\n" +
                "Next, your ${Device.word(act)} asks \"Allow USB debugging?\". Tick \"Always allow from this computer\" and choose Allow. " +
                "\"This computer\" is File Manager Plus on this ${Device.word(act)}; nothing leaves the device. You can undo this in Settings.")
            .setPositiveButton("Continue") { _, _ -> runControl(act, cmd, title, pkg, ok) }
            .setNegativeButton("Cancel", null).showTv()
    }

    /** Sends the command in the background and turns every possible failure into a clear next step. */
    private fun runControl(act: Activity, cmd: String, title: String, pkg: String?, ok: (String) -> Unit) {
        val busy = Busy(act, title) { }
        busy.say("Connecting…")
        bg.execute {
            val r = try { Result.success(Adb.shell(act.applicationContext, cmd) { busy.say("Waiting for you to choose Allow on the ${Device.word(act)}…") }) }
                    catch (e: Throwable) { Result.failure(e) }
            act.runOnUiThread {
                busy.close()
                if (act.isDestroyed) return@runOnUiThread
                r.onSuccess { setApproved(act, true); ok(it) }.onFailure { e ->
                    when (e) {
                        is AdbOff -> if (!Device.looksLikeTv(act)) phoneControl(act, pkg) else AlertDialog.Builder(act, R.style.DialogTheme).setTitle("Debugging is off")
                            .setMessage("To switch apps off or on, first turn on \"USB debugging\" (or \"Network debugging\") in the TV's Developer options.\n\n" +
                                "Developer options appear after you press OK seven times on Build number, in the TV's About page.")
                            .setPositiveButton("Open Developer options") { _, _ -> open(act, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
                            .setNegativeButton("Close", null).showTv()
                        is AdbRefused -> { setApproved(act, false); problem(act, "Permission was not given", "Try again, and choose Allow when the ${Device.word(act)} asks about debugging.") }
                        else -> problem(act, "It did not work", Ops.explain(e))
                    }
                }
            }
        }
    }

    /**
     * Phones keep the debugging service closed to apps until a computer opens it, and close it again at every restart.
     * Android's own page about the app can also switch many apps off, so that is offered first.
     */
    private fun phoneControl(act: Activity, pkg: String?) {
        val d = AlertDialog.Builder(act, R.style.DialogTheme).setTitle("Your phone needs one more step")
            .setMessage((if (pkg != null) "The quick way: open App info and use Android's own Disable or Enable button. Android offers it for most apps that came with the phone.\n\n" else "") +
                "To do it from here for any app: turn on USB debugging in Developer options, connect the phone to a computer once and run\n\nadb tcpip 5555\n\nThis lasts until the phone restarts.")
            .setNegativeButton("Close", null)
        if (pkg != null) d.setPositiveButton("App info") { _, _ -> appInfo(act, pkg) }
        d.showTv()
    }

    // =====================================================================================
    // Small helpers
    // =====================================================================================

    /** Opens a system screen, or says that this device does not have it. */
    fun open(act: Activity, i: Intent) {
        try { act.startActivity(i) } catch (_: Throwable) { Util.toast(act, "This device has no such screen") }
    }

    /** Opens Android's own page about an app. */
    fun appInfo(act: Activity, pkg: String) = open(act, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg")))

    /** Shows a problem in a dialog that stays until it has been read. */
    fun problem(act: Activity, title: String, text: String) {
        AlertDialog.Builder(act, R.style.DialogTheme).setTitle(title).setMessage(text).setPositiveButton("OK", null).showTv()
    }
}
