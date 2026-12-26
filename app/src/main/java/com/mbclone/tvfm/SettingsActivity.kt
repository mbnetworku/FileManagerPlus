package com.mbclone.tvfm

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Environment
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** All of the app's options in one place. */
class SettingsActivity : AppCompatActivity() {
    private lateinit var scr: Ui.Screen
    private val runs = ArrayList<(() -> Unit)?>()        // what pressing OK does, one entry per row
    private val prefs by lazy { getSharedPreferences("main", Context.MODE_PRIVATE) }
    private val pictures = HashMap<String, android.graphics.drawable.Drawable?>()   // of the other apps, drawn once

    /** Builds the screen with one list of options. */
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        scr = Ui.screen(this, "Settings")
        scr.hint.text = "${getString(R.string.app_name)} ${packageManager.getPackageInfo(packageName, 0).versionName}"
        scr.list.onClick = { runs.getOrNull(it)?.invoke() }
        setContentView(scr.root)
        render()
        scr.list.focusAt(0)
    }

    override fun onResume() { super.onResume(); render(); MoreApps.refresh(this) { if (!isDestroyed) render() } }

    /** Writes the list again so every row shows its current value. */
    private fun render() {
        val rows = ArrayList<Row>(); runs.clear()
        /** Adds a section title. */
        fun head(t: String) { rows.add(Row(t, header = true)); runs.add(null) }
        /** Adds one option with its current value on the right. */
        fun item(title: String, sub: String, value: String, icon: Int, run: () -> Unit) {
            rows.add(Row(title, sub, value, getDrawable(icon), tintIcon = true)); runs.add(run)
        }
        /** Adds an on/off option that is kept in the app's settings. */
        fun switch(title: String, sub: String, key: String, icon: Int, default: Boolean = false) {
            val on = prefs.getBoolean(key, default)
            item(title, sub, if (on) "On" else "Off", icon) { prefs.edit().putBoolean(key, !on).apply(); render() }
        }
        head("LOOK")
        item("Theme", "Colours of the app", if (Appearance.current(this) == Appearance.DARK) "Dark" else "White glass", R.drawable.ic_theme) { themeDialog() }
        if (!Ui.compact(this)) switch("Details panel", "Preview and action buttons on the right of the file list", "pane", R.drawable.ic_info, true)
        switch("Show hidden files", "Names that start with a dot", "hidden", R.drawable.ic_eye)
        head("DEVICE")
        item("Device type", byInput("Made for a remote control", "Made for touch"), if (Device.choice(this) == Device.AUTO) "Automatic: ${Device.word(this)}" else if (Device.isTv(this)) "TV" else "Phone or tablet", R.drawable.ic_device) { deviceDialog() }
        head("APPS")
        item("App control", "Lets the Apps screen disable and enable apps", if (AppTools.approved(this)) "Allowed" else "Not set up", R.drawable.ic_power) { controlDialog() }
        head("GENERAL")
        if (Build.VERSION.SDK_INT >= 30) item("All files access", "Needed for some folders and drives", if (Environment.isExternalStorageManager()) "Allowed" else "Basic", R.drawable.ic_storage) {
            AppTools.open(this, android.content.Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
        item("Check for updates", "Looks for a newer release on GitHub", "", R.drawable.ic_refresh) { Updater.check(this) }
        item("How to use", byInput("Remote control buttons", "Touch controls"), "", R.drawable.ic_help) { help() }
        head("MORE APPS")
        for (a in MoreApps.ALL) {
            rows.add(Row(a.name, a.about, MoreApps.word(this, a), pictures.getOrPut(a.pkg) { MoreApps.picture(this, a) })); runs.add { MoreApps.press(this, a) }
        }
        scr.list.rows = rows
    }

    /** Lets the user say what this device is, for when it was not recognised correctly. */
    private fun deviceDialog() {
        val found = if (Device.looksLikeTv(this)) "TV" else "phone or tablet"
        val values = arrayOf(Device.AUTO, Device.TV, Device.TOUCH)
        AlertDialog.Builder(this, R.style.DialogTheme).setTitle("This device is a")
            .setSingleChoiceItems(arrayOf("Automatic (found: $found)", "TV with a remote control", "Phone or tablet with touch"), values.indexOf(Device.choice(this))) { d, i ->
                val before = Device.isTv(this)
                d.dismiss(); Device.choose(this, values[i])
                if (Device.isTv(this) != before) recreate() else render()     // the other screens follow when they are shown again
            }.showTv()
    }

    /** Lets the user pick the standard look or a dark one. */
    private fun themeDialog() {
        val modes = arrayOf(Appearance.LIGHT, Appearance.DARK)
        AlertDialog.Builder(this, R.style.DialogTheme).setTitle("Theme")
            .setSingleChoiceItems(arrayOf("White glass (standard)", "Dark"), modes.indexOf(Appearance.current(this))) { d, i ->
                d.dismiss(); Appearance.choose(this, modes[i]); render()
            }.showTv()
    }

    /** Sets up or removes the permission that the Apps screen uses to disable and enable apps. */
    private fun controlDialog() {
        if (!AppTools.approved(this)) { AppTools.control(this, "echo ready", "Setting up") { Util.toast(this, "App control is ready"); render() }; return }
        AlertDialog.Builder(this, R.style.DialogTheme).setTitle("App control is allowed")
            .setMessage("File Manager Plus can disable and enable apps on this device.\n\nIf you remove this, it forgets its key and Android asks again next time.")
            .setPositiveButton("Keep", null)
            .setNegativeButton("Remove") { _, _ -> Adb.forget(this); AppTools.setApproved(this, false); render() }.showTv()
    }

    /** Explains the remote control, or the touch controls on a phone. */
    private fun help() {
        AlertDialog.Builder(this, R.style.DialogTheme).setTitle("How to use")
            .setMessage(if (Ui.compact(this)) "Tap a file or folder to open it.\nThe three dots next to it, or holding it, show everything you can do with it.\n" +
                "The menu at the top left has your drives, library and tools.\nBack goes up one folder.\n\n" +
                "To copy: choose Copy, open the other folder, then tap Paste here.\nFor several files: tap the tick box at the top, then the files.\n\n" +
                "Photos and PDF pages: pinch or double tap to zoom, swipe for the next one, tap for the buttons." else "OK opens a file or folder.\nRIGHT goes to the buttons for the file under the cursor: copy, move, rename, delete and more.\n" +
                "LEFT goes to your drives, library and tools.\nBACK goes up one folder.\nHolding OK, or MENU, also shows a file's actions.\n\n" +
                "To copy: choose Copy, open the other folder, then choose Paste here.\nFor several files: choose Select, then press OK on each one.")
            .setPositiveButton("OK", null).showTv()
    }
}
