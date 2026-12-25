package com.mbclone.tvfm

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.net.Uri
import java.io.File
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Installs apps that come as several APKs in one file: .apkm, .xapk, and the .apks files made by Extract. */
object ApkmInstaller {
    private val work = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** True for file types this installer handles. */
    fun handles(name: String) = Util.ext(name) in setOf("apkm", "apks", "xapk")

    /** Leaves out parts made for processors this device does not have, and duplicate sets inside developer bundles. */
    internal fun pick(all: List<ZipEntry>): List<ZipEntry> {
        val list = if (all.any { it.name.startsWith("splits/") }) all.filter { it.name.startsWith("splits/") } else all
        val abi = Regex("(arm64_v8a|armeabi_v7a|armeabi|x86_64|x86|mips64|mips)\\.apk$")
        val mine = Build.SUPPORTED_ABIS.map { it.replace('-', '_') }
        fun abiOf(e: ZipEntry) = abi.find(e.name)?.groupValues?.get(1)
        if (list.none { abiOf(it) in mine }) return list
        return list.filter { val a = abiOf(it); a == null || a in mine }
    }

    /** Checks the permission to install, then copies the parts into one Android install session. */
    fun install(ctx: Context, file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            Util.toast(ctx, "Allow File Manager Plus to install apps, then open this file again")
            try {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${ctx.packageName}")))
            } catch (_: Throwable) { }
            return
        }
        val app = ctx.applicationContext
        Util.toast(ctx, "Preparing ${file.name} for installation…")
        work.execute {
            val installer = app.packageManager.packageInstaller
            var sessionId = -1
            var committed = false
            try {
                ZipFile(file).use { zip ->
                    val apks = ArrayList<ZipEntry>()
                    val entries = zip.entries()
                    var bytes = 0L
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        if (entry.isDirectory || !entry.name.endsWith(".apk", ignoreCase = true)) continue
                        if (entry.size <= 0 || entry.size > 2L * 1024 * 1024 * 1024 ||
                            bytes > 2L * 1024 * 1024 * 1024 - entry.size || apks.size >= 128) {
                            error("This file contains too many APKs or exceeds 2 GB")
                        }
                        bytes += entry.size
                        apks.add(entry)
                    }
                    val all = apks.toList()
                    apks.clear(); apks.addAll(pick(all)); bytes = apks.sumOf { it.size }
                    if (apks.isEmpty()) error("No APK files were found in this file")

                    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                    params.setSize(bytes)
                    sessionId = installer.createSession(params)
                    installer.openSession(sessionId).use { session ->
                        // Stream each APK straight into Android's session; no extracted files remain on storage.
                        apks.forEachIndexed { index, entry ->
                            session.openWrite("part-$index.apk", 0, entry.size).use { output ->
                                zip.getInputStream(entry).use { input -> input.copyTo(output, 64 * 1024) }
                                session.fsync(output)
                            }
                            session.setStagingProgress((index + 1).toFloat() / apks.size)
                        }
                        val callback = Intent(app, ApkmInstallResult::class.java)
                        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                            (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                        val pending = PendingIntent.getBroadcast(app, sessionId, callback, flags)
                        session.commit(pending.intentSender)
                        committed = true
                    }
                }
            } catch (e: Throwable) {
                if (sessionId >= 0 && !committed) try { installer.abandonSession(sessionId) } catch (_: Throwable) { }
                main.post { Util.toast(app, "Cannot install: ${e.message ?: "invalid package"}") }
            }
        }
    }
}

/** Receives Android's confirmation request and the final installation result. */
class ApkmInstallResult : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirmation = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirmation == null) Util.toast(context, "Android did not provide an install screen")
                else try { context.startActivity(confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                     catch (e: Throwable) { Util.toast(context, "Cannot open install screen: ${e.message}") }
            }
            PackageInstaller.STATUS_SUCCESS -> Util.toast(context, "App installed")
            else -> Util.toast(context, "Install failed: " +
                (intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Android rejected the package"))
        }
    }
}
