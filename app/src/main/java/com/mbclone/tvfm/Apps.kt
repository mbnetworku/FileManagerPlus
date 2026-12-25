package com.mbclone.tvfm

import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Bundle
import android.text.format.DateUtils
import android.view.KeyEvent
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.util.concurrent.Executors

/**
 * Installed apps. The list is on the left; the panel on the right shows the app under the cursor with its actions:
 * open, extract the installer, disable or enable, uninstall, and Android's own info page.
 */
class AppsActivity : AppCompatActivity() {
    /** Which apps the list shows. */
    private enum class Tab(val title: String) { MINE("Installed"), SYSTEM("System"), OFF("Disabled") }

    /** One app with everything the list needs, read once in the background. */
    private class App(val info: PackageInfo, val label: String, val size: Long) {
        val pkg: String get() = info.packageName
        val on: Boolean get() = info.applicationInfo.enabled
        val system: Boolean get() = info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0
    }

    private lateinit var scr: Ui.Screen
    private var pane: DetailsPane? = null                // only on the TV layout
    private var all: List<App> = emptyList()
    private var shown: List<App> = emptyList()
    private val icons = HashMap<String, Drawable>()
    private var tab = Tab.MINE
    private var sort = 0
    private var query = ""
    private val tabs = HashMap<Tab, TextView>()
    private val bg = Executors.newSingleThreadExecutor()
    private var first = true

    /** Builds the screen: filter buttons, list and details panel. */
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        scr = Ui.screen(this, "Apps")
        Tab.values().forEach { t -> tabs[t] = Ui.button(this, t.title) { tab = t; query = ""; show(0) }.also { scr.bar.addView(it) } }
        scr.bar.addView(Ui.button(this, "Search") { searchDialog() })
        scr.bar.addView(Ui.button(this, "Sort") { sortDialog() })
        scr.list.onClick = { p -> details(shown[p]); if (pane?.enter() != true) menu(shown[p]) }
        scr.list.onLong = { p -> menu(shown[p]) }
        if (!Ui.compact(this)) {
            pane = DetailsPane(this) { scr.list.focusAt(scr.list.cursor) }
            scr.body.addView(pane, LinearLayout.LayoutParams(Ui.dp(this, 262), -1).apply { leftMargin = Ui.dp(this@AppsActivity, 10) })
            scr.list.onMove = { p -> shown.getOrNull(p)?.let { details(it) } }
            scr.list.onRight = { pane?.enter() == true }
        }
        setContentView(scr.root)
    }

    override fun onResume() { super.onResume(); load() }   // also refreshes after an uninstall

    override fun onDestroy() { bg.shutdownNow(); super.onDestroy() }

    /** Reads the installed apps in the background. Names come first; icons follow, so the list appears quickly. */
    private fun load() {
        if (first) scr.hint.text = "Reading installed apps…"
        bg.execute {
            val pm = packageManager
            val list = pm.getInstalledPackages(0).filter { it.applicationInfo != null }
                .map { App(it, pm.getApplicationLabel(it.applicationInfo).toString(), AppTools.size(it.applicationInfo)) }
            runOnUiThread { all = list; show(null) }
            val missing = list.filter { it.pkg !in icons }
            if (missing.isEmpty()) return@execute
            val loaded = missing.associate { it.pkg to try { pm.getApplicationIcon(it.info.applicationInfo) } catch (_: Throwable) { pm.defaultActivityIcon } }
            runOnUiThread { icons.putAll(loaded); show(null) }
        }
    }

    /** Applies the filter, search and order. [focus] = row to put the cursor on, or null to leave it where it is. */
    private fun show(focus: Int?) {
        val byName = compareBy<App> { it.label.lowercase() }
        val picked = all.filter { a ->
            if (query.isNotEmpty()) a.label.contains(query, true) || a.pkg.contains(query, true)
            else when (tab) { Tab.MINE -> !a.system; Tab.SYSTEM -> a.system && a.on; Tab.OFF -> !a.on }
        }.sortedWith(when (sort) { 1 -> compareByDescending { it.size }; 2 -> compareByDescending { it.info.lastUpdateTime }; else -> byName })
        shown = picked
        scr.list.rows = picked.map { a ->
            Row(a.label, a.pkg, (if (a.on) "" else "Disabled\n") + Util.size(a.size), icons[a.pkg] ?: getDrawable(R.drawable.ic_apps), tintIcon = a.pkg !in icons)
        }
        tabs.forEach { (t, v) ->
            v.text = "${t.title} ${all.count { a -> when (t) { Tab.MINE -> !a.system; Tab.SYSTEM -> a.system && a.on; Tab.OFF -> !a.on } }}"
            v.isSelected = query.isEmpty() && t == tab
        }
        scr.hint.text = when {
            query.isNotEmpty() -> "${picked.size} result(s) for \"$query\"   ·   BACK shows all apps"
            picked.isEmpty() -> "No apps here"
            pane != null -> "Press RIGHT or OK on an app to use its actions"
            else -> "Tap an app for its actions"
        }
        if (picked.isEmpty()) { pane?.icon(getDrawable(R.drawable.ic_apps), tint(R.color.text_dim)); pane?.text("No apps", emptyList()); pane?.actions(emptyList()); return }
        // Put the cursor on the list the first time and when the filter changed from inside it.
        if (first || (focus != null && !scr.bar.hasFocus())) { first = false; scr.list.focusAt(focus ?: 0) }
        details(picked[(focus ?: scr.list.cursor).coerceIn(0, picked.lastIndex)])
        if (focus != null) scr.list.scrollToPosition(focus)
    }

    /** Version, size, package name and dates of one app. */
    private fun facts(a: App): List<String> {
        val parts = AppTools.apks(a.info.applicationInfo).size
        fun date(t: Long) = DateUtils.formatDateTime(this, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_YEAR)
        return listOf(
            "Version ${a.info.versionName ?: "?"}   ·   ${Util.size(a.size)}",
            a.pkg,
            (if (a.system) "System app" else "Installed ${date(a.info.firstInstallTime)}") + if (a.on) "" else "   ·   Disabled",
            "Updated ${date(a.info.lastUpdateTime)}".takeIf { a.info.lastUpdateTime > a.info.firstInstallTime + 60_000 } ?: "",
            if (parts > 1) "Split app: $parts parts, saved as one .apks file" else "")
    }

    /** Fills the panel on the right with facts and actions for one app. */
    private fun details(a: App) {
        val p = pane ?: return
        p.icon(icons[a.pkg] ?: getDrawable(R.drawable.ic_apps), if (a.pkg in icons) null else tint(R.color.accent))
        p.text(a.label, facts(a)); p.actions(actions(a))
    }

    /** Everything that can be done with one app; used by the panel and by the pop-up menu. */
    private fun actions(a: App): List<Act> {
        val out = ArrayList<Act>()
        val launch = if (a.on) packageManager.getLeanbackLaunchIntentForPackage(a.pkg) ?: packageManager.getLaunchIntentForPackage(a.pkg) else null
        if (!a.on) out.add(Act("Enable", R.drawable.ic_power, primary = true) { setEnabled(a, true) })
        else if (launch != null) out.add(Act("Open", R.drawable.ic_open, primary = true) { AppTools.open(this, launch) })
        out.add(Act("Extract", R.drawable.ic_download, primary = a.on && launch == null) { AppTools.extractWithUi(this, a.info, a.label) })
        if (a.on) out.add(Act("Disable", R.drawable.ic_power) { setEnabled(a, false) })
        if (!a.system) out.add(Act("Uninstall", R.drawable.ic_delete, danger = true) { AppTools.open(this, Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.pkg}"))) })
        out.add(Act("App info", R.drawable.ic_info) { AppTools.appInfo(this, a.pkg) })
        return out
    }

    /** Disables or enables an app, then refreshes the list. */
    private fun setEnabled(a: App, on: Boolean) = AppTools.setEnabledWithUi(this, a.info, a.label, on) { load() }

    /** Pop-up version of the actions, for phones and for holding OK. */
    private fun menu(a: App) {
        val card = if (pane != null) null else FactCard(this).apply { icon(icons[a.pkg] ?: getDrawable(R.drawable.ic_apps), if (a.pkg in icons) null else tint(R.color.accent)); text(facts(a)) }
        Ui.menu(this, a.label, actions(a), card)
    }

    /** Asks how to order the list. */
    private fun sortDialog() {
        AlertDialog.Builder(this, R.style.DialogTheme).setTitle("Sort apps by")
            .setSingleChoiceItems(arrayOf("Name", "Largest first", "Recently updated"), sort) { d, i -> sort = i; d.dismiss(); show(0) }.showTv()
    }

    /** Asks for part of an app or package name and shows the matches from every filter. */
    private fun searchDialog() = askText(this, "Search apps", query, "Search", hint = "App name") { query = it.trim(); show(0) }

    /** BACK leaves a search first; MENU or INFO on the remote opens the actions of the app under the cursor. */
    override fun onKeyDown(code: Int, ev: KeyEvent): Boolean {
        if (code == KeyEvent.KEYCODE_BACK && query.isNotEmpty()) { query = ""; show(0); return true }
        if ((code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_INFO) && scr.list.hasFocus()) { shown.getOrNull(scr.list.cursor)?.let { menu(it) }; return true }
        return super.onKeyDown(code, ev)
    }
}
