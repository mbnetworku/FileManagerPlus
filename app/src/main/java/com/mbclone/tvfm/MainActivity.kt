package com.mbclone.tvfm

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.concurrent.Executors

/**
 * The file browser. On a TV: places on the left, files in the middle, and a panel on the right with a preview and the
 * actions for the file under the cursor. LEFT and RIGHT move between the three, so nothing needs a long press.
 * On a phone the places open as a pop-up and actions come from holding a file.
 */
class MainActivity : AppCompatActivity() {

    // ---------- State ----------
    private lateinit var prefs: android.content.SharedPreferences
    private val ui = Handler(Looper.getMainLooper())
    private val bg = Executors.newSingleThreadExecutor()

    private var cwd: File = Environment.getExternalStorageDirectory()
    private var all: List<Entry> = emptyList()
    private var searchMode = false
    private var searchQuery = ""
    private var gen = 0                                   // bumped on each navigation, so late results are ignored
    private val selected = LinkedHashSet<String>()
    private var selectMode = false
    private var clip: List<File> = emptyList()
    private var clipCut = false
    private var lastPos = 0
    // Save the exact browser state before opening a viewer or tool, then restore it on return.
    private data class BrowserSnapshot(
        val directory: String, val scrollPosition: Int, val focusPath: String?,
        val searchMode: Boolean, val query: String, val library: Lib?, val title: String?
    )
    private var returnSnapshot: BrowserSnapshot? = null
    private var pendingSavedBrowser: BrowserSnapshot? = null
    private var resumeOwnsRestore = false
    private var started = false
    private var pendingAfterGrant: (() -> Unit)? = null
    private var opRunning = false
    private var pendingOpen: Pair<File, String?>? = null   // folder (and file) another screen asked us to show
    private var pendingDrive: Volume? = null               // the drive we are asking write permission for
    private var paneGen = 0                                // bumped when the cursor moves, so late previews are ignored
    private val paneBg = Executors.newSingleThreadExecutor()

    // ---------- Views ----------
    private lateinit var root: LinearLayout
    private lateinit var statusText: TextView
    private lateinit var emptyText: TextView
    private lateinit var list: RecyclerView
    private lateinit var adapter: FileAdapter
    private lateinit var gate: LinearLayout                // the "please allow access" screen
    private var pane: DetailsPane? = null                  // TV only
    private var freeText: TextView? = null                 // phone only: free space under the list
    private var usage: ProgressBar? = null

    private val REQ_PERM = 11
    private val REQ_TREE = 12
    private val REQ_ALL_FILES = 13

    private fun dp(v: Int) = Ui.dp(this, v)

    /** Re-draws the list of drives when a USB stick or SD card is plugged in or pulled out. */
    private val driveWatcher = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { ui.postDelayed({ if (!isDestroyed) volumesChanged() }, 800) }
    }

    // =====================================================================================
    // Start-up
    // =====================================================================================

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        prefs = getSharedPreferences("main", Context.MODE_PRIVATE)
        // Preserve the open folder, cursor and clipboard when a theme change recreates this screen.
        if (b != null) {
            clip = b.getStringArrayList("clip")?.map { File(it) } ?: emptyList()
            clipCut = b.getBoolean("clipCut")
            selected.addAll(b.getStringArrayList("selected") ?: emptyList())
            selectMode = b.getBoolean("selectMode")
            pendingSavedBrowser = BrowserSnapshot(
                b.getString("dir") ?: cwd.path, b.getInt("position"), b.getString("focus"),
                b.getBoolean("search"), b.getString("query") ?: "",
                b.getString("library")?.let { name -> Lib.values().firstOrNull { it.name == name } },
                b.getString("title"))
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)   // do not sleep in the middle of browsing/copying
        buildUi()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = goBack()
        })
        registerReceiver(driveWatcher, IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED); addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT); addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL); addDataScheme("file")
        })
        askedToOpen(intent)
    }

    override fun onDestroy() {
        try { unregisterReceiver(driveWatcher) } catch (_: Throwable) { }
        gen++; paneBg.shutdownNow()
        if (::sideAdapter.isInitialized) sideAdapter.close()
        super.onDestroy()
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); askedToOpen(i) }

    /** Another screen (such as Apps, after extracting) can ask to show a folder with one file under the cursor. */
    private fun askedToOpen(i: Intent?) {
        val dir = i?.getStringExtra("dir")?.let { File(it) } ?: return
        i.removeExtra("dir")
        if (dir.isDirectory) pendingOpen = dir to i.getStringExtra("focus")
    }

    override fun onResume() {
        super.onResume()
        if (!hasAccess()) {
            root.visibility = View.GONE; gate.visibility = View.VISIBLE
            gate.findViewWithTag<View>("grant")?.requestFocus()
            return
        }
        gate.visibility = View.GONE; root.visibility = View.VISIBLE
        pane?.visibility = if (prefs.getBoolean("pane", true)) View.VISIBLE else View.GONE
        val target = pendingOpen
        if (target != null) {
            pendingOpen = null; returnSnapshot = null; pendingSavedBrowser = null; resumeOwnsRestore = false; started = true
            exitSearch(); rebuildSide(); go(target.first, target.second)
        } else if (!started) {
            started = true
            val last = prefs.getString("last", null)?.let { File(it) }
            rebuildSide()
            go(if (last != null && last.isDirectory) last else Environment.getExternalStorageDirectory(), null)
            pendingSavedBrowser?.let { snapshot ->
                pendingSavedBrowser = null
                returnSnapshot = snapshot
                restoreBrowser()
            }
        } else if (returnSnapshot != null && resumeOwnsRestore) {
            resumeOwnsRestore = false
            rebuildSide()
            restoreBrowser()
        } else if (!searchMode && !opRunning) {
            rebuildSide(); reload(null)               // pick up changes made outside the app
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("dir", cwd.path)
        outState.putInt("position", lastPos)
        outState.putString("focus", adapter.items.getOrNull(lastPos)?.file?.path)
        outState.putBoolean("search", searchMode)
        outState.putString("query", searchQuery)
        outState.putString("library", libMode?.name)
        outState.putString("title", viewTitle)
        outState.putStringArrayList("clip", ArrayList(clip.map { it.path }))
        outState.putBoolean("clipCut", clipCut)
        outState.putStringArrayList("selected", ArrayList(selected))
        outState.putBoolean("selectMode", selectMode)
        super.onSaveInstanceState(outState)
    }

    // =====================================================================================
    // Storage permission
    // =====================================================================================

    private fun hasAccess(): Boolean {
        if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) return true
        if (Build.VERSION.SDK_INT < 23) return true
        val rw = checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        return rw && Environment.getExternalStorageDirectory().list() != null
    }

    private fun askAllFiles() {
        if (Build.VERSION.SDK_INT >= 30) {
            // Try the page for this app, then the general list; some TVs have neither.
            val tries = listOf(
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")),
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            )
            for (i in tries) {
                if (i.resolveActivity(packageManager) != null) {
                    try { startActivityForResult(i, REQ_ALL_FILES); return } catch (_: Throwable) { }
                }
            }
            Util.toast(this, "This device has no 'All files access' screen. Using the basic storage permission instead.")
        }
        askBasic()
    }

    private fun askBasic() {
        requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE), REQ_PERM)
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        if (code == REQ_PERM && !hasAccess()) {
            Util.toast(this, "Storage permission was not granted. The app cannot show files without it.")
        }
    }

    // =====================================================================================
    // UI construction
    // =====================================================================================

    /** Phones and small tablets get a different layout (places in a pop-up, scrolling bars) than TVs. */
    private val compact: Boolean by lazy { Ui.compact(this) }
    private var placesDlg: AlertDialog? = null
    private lateinit var sideList: RecyclerView
    private lateinit var sideAdapter: SideAdapter
    private lateinit var titleText: TextView
    private lateinit var crumbs: LinearLayout
    private lateinit var crumbScroll: HorizontalScrollView
    private var actionBar: LinearLayout? = null            // phone only: selection and paste buttons
    private lateinit var iconView: android.widget.ImageView
    private lateinit var selectTool: View
    private lateinit var pasteTool: View
    private val filters = linkedMapOf<Lib, TextView>()
    private var gridMode = true
    private var firstFocus = true
    private var libMode: Lib? = null
    private var viewTitle: String? = null
    private val libLinks = HashMap<Lib, SLink>()
    private var trashLink: SLink? = null

    /** One toolbar button: icon and label on a TV, a round icon on a phone. */
    private fun tool(res: Int, label: String, onClick: () -> Unit): View {
        if (!compact) return Ui.iconButton(this, Act(label, res, run = onClick), R.drawable.bg_toolbar_action, 34, 12f).apply {
            setPadding(dp(9), 0, dp(10), 0)
            (getChildAt(0).layoutParams as LinearLayout.LayoutParams).rightMargin = dp(6)
            layoutParams = LinearLayout.LayoutParams(-2, dp(34)).apply { marginStart = dp(1); marginEnd = dp(1) }
            // DOWN always goes back to the file the cursor was on, also from the buttons above the details panel.
            setOnKeyListener { _, code, ev -> if (ev.action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DPAD_DOWN) { focusFiles(); true } else false }
        }
        return android.widget.ImageView(this).apply {
            setImageResource(res); imageTintList = tints(R.color.on_row_accent); contentDescription = label
            if (Build.VERSION.SDK_INT >= 26) tooltipText = label
            setPadding(dp(11), dp(11), dp(11), dp(11))
            background = getDrawable(R.drawable.bg_icon); isFocusable = true; isClickable = true
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { leftMargin = dp(4) }
        }
    }

    /** The icon inside a toolbar button made by [tool]. */
    private fun iconOf(v: View) = (v as? ViewGroup)?.getChildAt(0) as? android.widget.ImageView ?: v as android.widget.ImageView

    /** Builds the whole screen once. */
    private fun buildUi() {
        val frame = FrameLayout(this).apply { background = Glass.backdrop(this@MainActivity) }
        setContentView(frame)
        // Start with rows; after that the user's own choice is kept.
        gridMode = prefs.getBoolean("grid", false)
        root = LinearLayout(this).apply {
            orientation = if (compact) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            clipChildren = false; clipToPadding = false
            // Keep clear of the edge that some TVs cut off.
            if (compact) setPadding(dp(10), dp(8), dp(10), dp(8)) else setPadding(dp(18), dp(15), dp(18), dp(15))
        }
        frame.addView(root, ViewGroup.LayoutParams(-1, -1))

        sideAdapter = SideAdapter(this, { dir -> exitSearch(); selected.clear(); selectMode = false; go(dir, null) },
            { placesDlg?.dismiss() }, { prefs.getBoolean("hidden", false) }, { focusFiles() })
        sideList = RecyclerView(this).apply { layoutManager = LinearLayoutManager(this@MainActivity); adapter = sideAdapter; itemAnimator = null; clipToPadding = false; setPadding(dp(3), dp(2), dp(3), dp(2)) }
        adapter = FileAdapter(this, ::onEntryClick, ::showActions, { lastPos = it; updatePane() }, { sideAdapter.focusCurrent() }, { enterPane() },
            { !compact && (if (pasteTool.visibility == View.VISIBLE) pasteTool else selectTool).requestFocus() })
        list = RecyclerView(this).apply { itemAnimator = null; clipToPadding = false; setPadding(dp(4), dp(4), dp(4), dp(4)) }
        titleText = TextView(this).apply {
            textSize = 20f; typeface = android.graphics.Typeface.DEFAULT_BOLD; setTextColor(tint(R.color.text)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }
        statusText = TextView(this).apply { textSize = 11.5f; setTextColor(tint(R.color.text_dim)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        crumbs = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        crumbScroll = HorizontalScrollView(this).apply { isFocusable = false; isHorizontalScrollBarEnabled = false; addView(crumbs) }
        val view = tool(R.drawable.ic_view_grid, "View") { toggleView() }
        iconView = iconOf(view)
        selectTool = tool(R.drawable.ic_checkbox, "Select") { toggleSelectMode() }
        pasteTool = tool(R.drawable.ic_paste, "Paste") { paste() }
        emptyText = TextView(this).apply {
            textSize = 14f; setTextColor(tints(R.color.on_row_dim)); gravity = Gravity.CENTER; visibility = View.GONE; setPadding(dp(22), dp(12), dp(22), dp(12)); background = getDrawable(R.drawable.bg_side)
            isFocusable = !compact
            setOnKeyListener { _, code, ev ->
                if (compact || ev.action != KeyEvent.ACTION_DOWN) false
                else when (code) { KeyEvent.KEYCODE_DPAD_LEFT -> sideAdapter.focusCurrent(); KeyEvent.KEYCODE_DPAD_RIGHT -> enterPane(); else -> false }
            }
        }
        applyViewMode()
        val files = FrameLayout(this).apply { addView(list, ViewGroup.LayoutParams(-1, -1)); addView(emptyText, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER)) }
        if (compact) buildPhone(files, view) else buildTv(files, view)
        buildGate(frame)
        updateButtons()
        // After a mouse click or a touch nothing is highlighted. The next remote key then starts from the open file.
        if (!compact) frame.viewTreeObserver.addOnTouchModeChangeListener { touch -> if (!touch && root.visibility == View.VISIBLE && Ui.cursorLost(root)) root.post { focusFiles() } }
    }

    /** TV: a glass side panel, a title with a floating toolbar, the files, and the details panel. */
    private fun buildTv(files: View, view: View) {
        val side = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = Glass.panel(context, 24); setPadding(dp(7), dp(11), dp(7), dp(7)) }
        side.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), 0, 0, dp(4))
            addView(android.widget.ImageView(context).apply { setImageResource(R.drawable.ic_logo) }, LinearLayout.LayoutParams(dp(25), dp(25)))
            addView(TextView(context).apply { text = getString(R.string.app_name); textSize = 13.5f; maxLines = 1; setTextColor(tint(R.color.text)); typeface = android.graphics.Typeface.DEFAULT_BOLD; setPadding(dp(8), 0, 0, 0) })
        })
        side.addView(sideList, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(side, LinearLayout.LayoutParams(dp(184), -1).apply { rightMargin = dp(12) })

        val main = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
        root.addView(main, LinearLayout.LayoutParams(0, -1, 1f))
        val tools = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; background = Glass.panel(context, 21); setPadding(dp(4), dp(4), dp(4), dp(4)); clipChildren = false }
        listOf(pasteTool, selectTool, tool(R.drawable.ic_search, "Search") { searchDialog() }, tool(R.drawable.ic_add, "New") { addMenu() },
            view, tool(R.drawable.ic_sort, "Sort") { sortDialog() }, tool(R.drawable.ic_more, "More") { moreMenu() }).forEach { tools.addView(it) }
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        names.addView(LinearLayout(this).apply {
            gravity = Gravity.BOTTOM; setPadding(dp(8), 0, 0, 0)
            addView(titleText, LinearLayout.LayoutParams(-2, -2))
            addView(statusText, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(9); bottomMargin = dp(3) })
        })
        names.addView(crumbScroll)
        main.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; clipChildren = false
            addView(names, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(10) }); addView(tools, LinearLayout.LayoutParams(-2, dp(42)))
        }, LinearLayout.LayoutParams(-1, dp(48)).apply { bottomMargin = dp(9) })

        val body = LinearLayout(this).apply { clipChildren = false }
        body.addView(FrameLayout(this).apply { background = Glass.panel(context, 22); setPadding(dp(3), dp(3), dp(3), dp(3)); addView(files) }, LinearLayout.LayoutParams(0, -1, 1f))
        pane = DetailsPane(this) { focusFiles() }.also { body.addView(it, LinearLayout.LayoutParams(dp(224), -1).apply { leftMargin = dp(11) }) }
        main.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
    }

    /** Phone: title bar, a scrolling strip of tools, filters, the files, and a bar for selecting and pasting. */
    private fun buildPhone(files: View, view: View) {
        fun strip(inner: View) = HorizontalScrollView(this).apply { isFocusable = false; isHorizontalScrollBarEnabled = false; addView(inner) }
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; background = Glass.panel(context, 26); setPadding(dp(4), dp(4), dp(8), dp(4))
            addView(tool(R.drawable.ic_menu, "Places") { showPlaces() })
            addView(titleText, LinearLayout.LayoutParams(0, -2, 1f).apply { leftMargin = dp(10) })
            addView(tool(R.drawable.ic_search, "Search") { searchDialog() }); addView(tool(R.drawable.ic_more, "More") { moreMenu() })
        })
        root.addView(crumbScroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
        val tools = LinearLayout(this)
        listOf(pasteTool, selectTool, tool(R.drawable.ic_add, "New") { addMenu() }, view, tool(R.drawable.ic_sort, "Sort") { sortDialog() }).forEach { tools.addView(it) }
        for ((lib, icon) in listOf(Lib.IMAGES to R.drawable.ic_image, Lib.AUDIO to R.drawable.ic_music, Lib.VIDEO to R.drawable.ic_movie,
            Lib.DOCS to R.drawable.ic_doc, Lib.LARGE to R.drawable.ic_tag, Lib.WEEK to R.drawable.ic_history)) {
            // A second press on the open filter goes back to the folder.
            val chip = Ui.button(this, lib.title) { if (libMode == lib) { exitSearch(); reload(null) } else openLibrary(lib) }
            chip.background = getDrawable(R.drawable.bg_chip)
            getDrawable(icon)!!.mutate().let { d -> d.setTint(tint(R.color.accent)); d.setBounds(0, 0, dp(16), dp(16)); chip.setCompoundDrawables(d, null, null, null); chip.compoundDrawablePadding = dp(6) }
            (chip.layoutParams as LinearLayout.LayoutParams).leftMargin = dp(4)
            filters[lib] = chip; tools.addView(chip)
        }
        root.addView(strip(tools), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(2); bottomMargin = dp(8) })
        root.addView(FrameLayout(this).apply { background = Glass.panel(context, 22); setPadding(dp(3), dp(3), dp(3), dp(3)); addView(files) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE; setPadding(0, dp(8), 0, 0) }
        actionBar = bar
        root.addView(strip(bar))
        val free = TextView(this).apply { textSize = 11f; setTextColor(tint(R.color.text_dim)) }
        val meter = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; progressDrawable = getDrawable(R.drawable.bar_usage) }
        freeText = free; usage = meter
        root.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dp(8), dp(6), dp(8), 0)
            addView(statusText, LinearLayout.LayoutParams(0, -2, 1f))
            addView(LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; addView(free); addView(meter, LinearLayout.LayoutParams(-1, dp(4))) })
        })
    }

    /** The screen shown until storage access is allowed. */
    private fun buildGate(frame: FrameLayout) {
        gate = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setPadding(dp(16), dp(16), dp(16), dp(16)); visibility = View.GONE }
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; background = Glass.panel(context, 28); setPadding(dp(32), dp(26), dp(32), dp(26)) }
        box.addView(TextView(this).apply { text = "${getString(R.string.app_name)} needs access to your files"; textSize = 20f; typeface = android.graphics.Typeface.DEFAULT_BOLD; setTextColor(tint(R.color.text)); gravity = Gravity.CENTER })
        box.addView(TextView(this).apply {
            text = "Choose \"Allow all files\", switch the permission on for this app, then go back to return here.\nIf your ${Device.word(this@MainActivity)} has no such screen, use the basic permission instead."
            textSize = 14f; setTextColor(tint(R.color.text_dim)); gravity = Gravity.CENTER; setPadding(0, dp(10), 0, dp(18))
        })
        box.addView(Ui.button(this, "Allow all files") { askAllFiles() }.apply { tag = "grant"; background = getDrawable(R.drawable.bg_primary); layoutParams = LinearLayout.LayoutParams(dp(270), dp(44)) })
        box.addView(Ui.button(this, "Use basic storage permission") { askBasic() }.apply { layoutParams = LinearLayout.LayoutParams(dp(270), dp(44)).apply { topMargin = dp(10) } })
        gate.addView(box, LinearLayout.LayoutParams(-2, -2))
        frame.addView(gate, ViewGroup.LayoutParams(-1, -1))
    }

    /** How many tiles fit next to each other. */
    private fun columns(): Int {
        val taken = if (compact) 26 else 260 + if (prefs.getBoolean("pane", true)) 235 else 0
        return ((resources.configuration.screenWidthDp - taken) / 116).coerceAtLeast(2)
    }

    /** Turning a phone changes how many tiles fit; the open folder and the place in the list stay as they are. */
    override fun onConfigurationChanged(c: android.content.res.Configuration) {
        super.onConfigurationChanged(c)
        (list.layoutManager as? androidx.recyclerview.widget.GridLayoutManager)?.spanCount = columns()
    }

    /** Tiles (grid) or rows (list), remembered between runs. */
    private fun applyViewMode() {
        adapter.grid = gridMode
        list.layoutManager = if (gridMode) androidx.recyclerview.widget.GridLayoutManager(this, columns()) else LinearLayoutManager(this)
        list.adapter = adapter
        iconView.setImageResource(if (gridMode) R.drawable.ic_view_list else R.drawable.ic_view_grid)
    }

    /** Switches between tiles and rows without losing the place in the list. */
    private fun toggleView() {
        gridMode = !gridMode
        prefs.edit().putBoolean("grid", gridMode).apply()
        applyViewMode()
        showEntries(null)
    }

    /** Puts the cursor back on the file it was on, or on the "empty" text. */
    private fun focusFiles() { if (adapter.items.isNotEmpty()) focusRow(lastPos.coerceIn(0, adapter.items.lastIndex), 0, true) else emptyText.requestFocus() }

    // ---------- Details panel ----------

    /** Moves the cursor into the details panel, if it is shown. */
    private fun enterPane(): Boolean = pane?.let { it.visibility == View.VISIBLE && it.enter() } == true

    /** Shows the file under the cursor (or the selection) in the details panel. */
    private fun updatePane() {
        val p = pane ?: return
        val my = ++paneGen
        if (p.visibility != View.VISIBLE) return
        if (selectMode || selected.isNotEmpty()) {
            val names = selected.map { File(it).name }
            p.icon(getDrawable(R.drawable.ic_selectall), tint(R.color.accent))
            p.text("${names.size} selected", if (names.isEmpty()) listOf("Press OK on files to tick them.") else names.take(5) + if (names.size > 5) listOf("and ${names.size - 5} more") else emptyList())
            p.actions(selectionActions()); return
        }
        val e = adapter.items.getOrNull(lastPos)
        if (e == null) {
            p.icon(getDrawable(R.drawable.ic_folder)); p.text(titleText.text.toString(), listOf(if (searchMode) "Nothing to show" else "Empty folder"))
            p.actions(if (searchMode) emptyList() else listOfNotNull(pasteAction(null), Act("New folder", R.drawable.ic_newfolder, primary = true) { newFolder() }, Act("New text file", R.drawable.ic_doc, primary = true) { newTextFile() }))
            return
        }
        val kind = Util.kindOf(e.file, e.isDir)
        val facts = listOf(if (e.isDir) "Folder" else "${Util.ext(e.file.name).uppercase().ifEmpty { "File" }}   ·   ${Util.size(e.size)}", Util.date(e.mtime))
        p.icon(FileIcons.big(this, e.file, e.isDir)); p.text(e.file.name, facts); p.actions(fileActions(e, kind))
        // Previews need reading the file, so wait until the cursor rests and do that in the background.
        ui.postDelayed({
            if (my == paneGen && !isDestroyed) paneBg.execute {
                if (my != paneGen) return@execute
                val more = try { FileFacts.read(this, e.file, kind) } catch (_: Throwable) { FileFacts.None }
                ui.post { if (my == paneGen) { p.text(e.file.name, facts + more.lines); more.picture?.let { p.picture(it) }; more.icon?.let { p.icon(it) } } }
            }
        }, 140)
    }

    /** The Paste button, when something was copied. [into] = folder to paste into, or null for the open folder. */
    private fun pasteAction(into: File?): Act? =
        if (clip.isEmpty() || searchMode && into == null) null
        else Act(if (into != null) "Paste in folder" else "Paste ${clip.size} here", R.drawable.ic_paste, primary = true) { paste(into ?: cwd) }

    /** The most useful actions for one file; "More" opens the full menu. */
    private fun fileActions(e: Entry, kind: Kind): List<Act> {
        val f = listOf(e.file)
        val open = when (kind) { Kind.VIDEO, Kind.AUDIO -> "Play" to R.drawable.ic_play; Kind.APK -> "Install" to R.drawable.ic_download; Kind.ARCHIVE -> "Extract" to R.drawable.ic_zip; else -> "Open" to R.drawable.ic_open }
        val paste = pasteAction(null)
        return listOfNotNull(paste, Act(open.first, open.second, primary = paste == null) { onEntryClick(e) },
            Act("Copy", R.drawable.ic_copy) { setClip(f, false) }, Act("Move", R.drawable.ic_cut) { setClip(f, true) },
            Act("Rename", R.drawable.ic_edit) { renameDialog(e.file) },
            Act(if (Library.isFav(this, e.file)) "Unstar" else "Favorite", R.drawable.ic_star) { toggleFavorite(e.file) },
            Act("Delete", R.drawable.ic_delete, danger = true) { confirmDelete(f) },
            Act("More", R.drawable.ic_more) { showActions(e) })
    }

    /** Actions for all ticked items. */
    private fun selectionActions(): List<Act> = listOf(
        Act("Done", R.drawable.ic_check, primary = true) { clearSelection() },
        Act("Copy", R.drawable.ic_copy) { withTicked { setClip(it, false) } }, Act("Move", R.drawable.ic_cut) { withTicked { setClip(it, true) } },
        Act("Make ZIP", R.drawable.ic_zip) { withTicked { zipDialog(it) } }, Act("Share", R.drawable.ic_share) { withTicked { Util.share(this, it) } },
        Act("Delete", R.drawable.ic_delete, danger = true) { withTicked { confirmDelete(it) } }, Act("Select all", R.drawable.ic_selectall) { selectAll() })

    /** Runs [block] on the ticked items, or asks for some to be ticked first. */
    private fun withTicked(block: (List<File>) -> Unit) { if (selected.isEmpty()) Util.toast(this, byInput("Press OK on files to tick them first", "Tap files to tick them first")) else block(selected.map { File(it) }) }

    private fun selectAll() { selectMode = true; adapter.items.forEach { selected.add(it.file.path) }; refreshList(); updateButtons() }
    private fun clearSelection() { selected.clear(); selectMode = false; refreshList(); updateButtons() }

    /** Adds a file to Favorites or takes it out. */
    private fun toggleFavorite(f: File) {
        val on = Library.toggleFav(this, f)
        Util.toast(this, if (on) "Added to Favorites" else "Removed from Favorites")
        refreshLibCounts()
        if (libMode == Lib.FAVORITES) openLibrary(Lib.FAVORITES) else updatePane()
    }

    // ---------- Left panel, path bar, library views ----------

    /** Phone layout: the drives, library and tools open as a pop-up. */
    private fun showPlaces() {
        if (placesDlg?.isShowing == true) return
        (sideList.parent as? ViewGroup)?.removeView(sideList)
        val box = FrameLayout(this).apply { addView(sideList, FrameLayout.LayoutParams(-1, dp(440)).apply { setMargins(dp(14), 0, dp(14), 0) }) }
        placesDlg = AlertDialog.Builder(this, R.style.DialogTheme).setTitle(R.string.app_name).setView(box).setNegativeButton("Close", null).create().also { d ->
            d.setOnDismissListener { box.removeView(sideList) }
            d.show(); Glass.frost(d)
        }
    }

    /** Lists the drives, library views and tools in the side panel. */
    private fun rebuildSide() {
        val vols = Volumes.list(this)
        val drives = vols.map {
            var used = -1; var free: String? = null
            try { val s = android.os.StatFs(it.root.path); used = ((s.totalBytes - s.availableBytes) * 1000 / s.totalBytes.coerceAtLeast(1)).toInt(); free = Util.size(s.availableBytes) + " free" } catch (_: Throwable) { }
            SNode(it.root, it.label, 0, if (it.removable) R.drawable.ic_usb else R.drawable.ic_storage, sub = free, used = used)
        }
        val old = libLinks.mapValues { it.value.sub }; val oldTrash = trashLink?.sub
        libLinks.clear()
        fun lib(l: Lib, icon: Int) = SLink(l.title, icon, null, "lib:" + l.name, { lastPos = 0; openLibrary(l) }, old[l]).also { libLinks[l] = it }
        fun screen(label: String, icon: Int, c: Class<*>) = SLink(label, icon, null, null, { openChild(Intent(this, c)) })
        val trash = SLink("Trash", R.drawable.ic_delete, null, null, { openChild(Intent(this, TrashActivity::class.java)) }, oldTrash).also { trashLink = it }
        val library = listOf(lib(Lib.RECENT, R.drawable.ic_recent), lib(Lib.FAVORITES, R.drawable.ic_star), lib(Lib.IMAGES, R.drawable.ic_image),
            lib(Lib.VIDEO, R.drawable.ic_movie), lib(Lib.AUDIO, R.drawable.ic_music), lib(Lib.DOCS, R.drawable.ic_doc))
        val tools = listOf(screen("Apps", R.drawable.ic_apps, AppsActivity::class.java),
            screen("Network", R.drawable.ic_cloud, com.mbclone.tvfm.remote.RemoteHomeActivity::class.java),
            SLink("Duplicates", R.drawable.ic_dups, null, null, { openDuplicates() }), trash,
            screen("Settings", R.drawable.ic_settings, SettingsActivity::class.java))
        val folders = if (!compact) emptyList() else listOf(
            Triple("Downloads", Environment.DIRECTORY_DOWNLOADS, R.drawable.ic_download), Triple("Camera", Environment.DIRECTORY_DCIM, R.drawable.ic_camera),
            Triple("Pictures", Environment.DIRECTORY_PICTURES, R.drawable.ic_image), Triple("Movies", Environment.DIRECTORY_MOVIES, R.drawable.ic_movie)
        ).mapNotNull { (label, d, icon) -> Environment.getExternalStoragePublicDirectory(d).takeIf { it.isDirectory }?.let { SLink(label, icon, it, null, null) } }
        sideAdapter.setSections(listOfNotNull(Section(null, drives), if (folders.isEmpty()) null else Section("FOLDERS", folders), Section("LIBRARY", library), Section("TOOLS", tools)), vols.map { it.root })
        sideAdapter.reveal(cwd)
        refreshLibCounts()
    }

    /** Looks for duplicate files on the drive that is open now. */
    private fun openDuplicates() = openChild(Intent(this, DuplicatesActivity::class.java).putExtra("root", (Volumes.of(this, cwd)?.root ?: Environment.getExternalStorageDirectory()).path))

    /** Fills in the item counts next to the Library entries, without slowing the screen down. */
    private fun refreshLibCounts() {
        bg.execute {
            val counts = libLinks.keys.toList().associateWith { Library.count(this, it) }
            val trash = try { Trash.list(this).size } catch (_: Throwable) { 0 }
            ui.post {
                counts.forEach { (l, n) -> libLinks[l]?.sub = if (n > 0) "$n" else "" }
                trashLink?.sub = if (trash > 0) "$trash" else ""
                sideAdapter.refresh()
            }
        }
    }

    /** Shows a ready-made view (all pictures, recent files...). It reuses the search results list. */
    private fun openLibrary(l: Lib) {
        selected.clear(); selectMode = false
        libMode = l; viewTitle = l.title; searchMode = true; searchQuery = l.title
        sideAdapter.markOpen("lib:" + l.name)
        val myGen = ++gen
        val keep = lastPos
        all = emptyList(); showEntries(null, true); emptyText.text = "Loading…"
        bg.execute {
            val res = Library.query(this, l)
            ui.post { if (myGen == gen) { all = res; lastPos = keep; showEntries(null, true) } }
        }
    }

    private fun updateTitle() {
        titleText.text = when {
            searchMode -> viewTitle ?: "Search"
            else -> {
                val vol = Volumes.of(this, cwd)
                if (vol != null && cwd.path == vol.root.path) vol.label else cwd.name.ifEmpty { "Storage" }
            }
        }
    }

    /** The path as clickable pieces: Drive › Folder › Subfolder. Pressing one jumps straight there. */
    private fun buildCrumbs(count: Int) {
        updateTitle()
        filters.forEach { (key, tab) -> tab.isSelected = libMode == key }
        crumbs.removeAllViews()
        // On a TV the title already names a drive or library view, so the path is only shown inside folders.
        val top = if (searchMode) viewTitle != null else cwd.path == Volumes.of(this, cwd)?.root?.path
        crumbScroll.visibility = if (!compact && top) View.GONE else View.VISIBLE
        if (searchMode) {
            crumbs.addView(chip(if (viewTitle != null) "${viewTitle}  ($count)" else "Search: \"$searchQuery\"  ($count found)", null, true)); return
        }
        val vol = Volumes.of(this, cwd)
        val root = vol?.root ?: Environment.getExternalStorageDirectory()
        val segs = ArrayList<Pair<String, File>>()
        segs.add((vol?.label ?: "Storage") to root)
        var p = root
        val rel = cwd.path.removePrefix(root.path).trim('/')
        if (rel.isNotEmpty()) for (part in rel.split('/')) { p = File(p, part); segs.add(part to p) }
        segs.forEachIndexed { i, (label, f) ->
            if (i > 0) crumbs.addView(android.widget.ImageView(this).apply {
                setImageResource(R.drawable.ic_chevron); setColorFilter(tint(R.color.text_dim)); layoutParams = LinearLayout.LayoutParams(dp(14), dp(14))
            })
            val last = i == segs.size - 1
            crumbs.addView(chip(label, { if (f != cwd) { exitSearch(); selected.clear(); selectMode = false; go(f, null) } }, last))
        }
        crumbScroll.post { crumbScroll.scrollTo(crumbs.width, 0) }                // keep the current folder in view
    }

    /** One piece of the path. The last piece is where we are, so it cannot be pressed. */
    private fun chip(label: String, onClick: (() -> Unit)?, last: Boolean): TextView = TextView(this).apply {
        text = label; textSize = if (compact) 13f else 11.5f; maxLines = 1
        setTextColor(tints(if (last) R.color.on_row_accent else R.color.on_row_dim))
        val v = dp(if (compact) 7 else 3); setPadding(dp(8), v, dp(8), v); background = getDrawable(R.drawable.bg_path)
        isFocusable = !last; isClickable = !last
        if (!last) setOnClickListener { onClick?.invoke() }
    }

    // ---------- Selection / paste bar (phone) ----------

    /** Shows the selection or paste buttons under the list on a phone; a TV has them in the details panel. */
    private fun updateActionBar() {
        val bar = actionBar ?: return
        bar.removeAllViews()
        val acts = when {
            selected.isNotEmpty() || selectMode -> selectionActions()
            clip.isNotEmpty() -> listOf(Act("Paste here", R.drawable.ic_paste) { paste() }, Act("Cancel", R.drawable.ic_close) { cancelClip() })
            else -> emptyList()
        }
        acts.forEach { a -> bar.addView(RailButton(this, a.icon, a.label).apply { setOnClickListener { a.run() } }) }
        bar.visibility = if (acts.isEmpty()) View.GONE else View.VISIBLE
    }

    /** Forgets what was copied or cut. */
    private fun cancelClip() { clip = emptyList(); com.mbclone.tvfm.remote.AppClip.files = emptyList(); updateButtons(); updateStatus() }

    private fun volumesChanged() {
        rebuildSide()
        // If the drive we were browsing disappeared, fall back to the internal storage.
        if (!cwd.exists()) { selected.clear(); exitSearch(); go(Environment.getExternalStorageDirectory(), null) }
    }

    // =====================================================================================
    // Navigation and listing
    // =====================================================================================

    private fun go(dir: File, focusName: String?) {
        gen++ // Ignore outstanding search results as soon as the user changes folders.
        cwd = dir
        prefs.edit().putString("last", dir.path).apply()
        lastPos = 0
        if (::sideAdapter.isInitialized) { sideAdapter.currentKey = null; sideAdapter.reveal(dir) }
        reload(focusName, true)
    }

    /** Back button: leave a selection or search first, then go up a folder, and finally exit. */
    private fun goBack() {
        when {
            placesDlg?.isShowing == true -> placesDlg?.dismiss()
            opRunning -> Unit
            pane?.hasFocus() == true -> focusFiles()               // from the action buttons back to the file
            selected.isNotEmpty() || selectMode -> clearSelection()
            searchMode -> { exitSearch(); reload(null, true) }
            else -> {
                val vol = Volumes.of(this, cwd)
                val p = cwd.parentFile
                if (p == null || vol == null || cwd.path == vol.root.path) finish() else go(p, cwd.name)
            }
        }
    }

    private fun exitSearch() {
        gen++ // Old recursive search callbacks must never replace the normal folder listing.
        searchMode = false; searchQuery = ""; libMode = null; viewTitle = null
        if (::sideAdapter.isInitialized) sideAdapter.markOpen(null)
    }

    private fun openChild(intent: Intent) {
        val focusPath = adapter.items.getOrNull(lastPos)?.file?.path
        returnSnapshot = BrowserSnapshot(cwd.path, lastPos, focusPath, searchMode, searchQuery, libMode, viewTitle)
        resumeOwnsRestore = true
        startActivity(intent)
    }

    private fun restoreBrowser() {
        val state = returnSnapshot ?: return
        returnSnapshot = null
        resumeOwnsRestore = false
        val directory = File(state.directory)
        if (!directory.isDirectory) return
        cwd = directory
        searchMode = state.searchMode
        searchQuery = state.query
        libMode = state.library
        viewTitle = state.title
        lastPos = state.scrollPosition
        if (searchMode && libMode != null) {
            sideAdapter.markOpen("lib:" + libMode!!.name)
            val token = ++gen
            val library = libMode!!
            bg.execute {
                val results = Library.query(this, library)
                ui.post { if (token == gen) { all = results; showEntries(null); restoreCursor(state) } }
            }
        } else if (searchMode && searchQuery.isNotBlank()) {
            all = emptyList()
            runSearch(searchQuery, state)
        } else {
            searchMode = false
            sideAdapter.markOpen(null)
            reload(state.focusPath?.let { File(it).name }, true)
            list.post { list.scrollToPosition(state.scrollPosition.coerceAtLeast(0)) }
        }
    }

    private fun restoreCursor(state: BrowserSnapshot) {
        val items = adapter.items
        val found = state.focusPath?.let { path -> items.indexOfFirst { it.file.path == path } } ?: -1
        val index = if (found >= 0) found else state.scrollPosition.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        lastPos = index
        if (items.isNotEmpty()) {
            list.scrollToPosition(index)
            focusRow(index, 0, true)
        }
    }

    private fun reload(focusName: String?, forceContentFocus: Boolean = false) {
        val myGen = ++gen
        val dir = cwd
        val hidden = prefs.getBoolean("hidden", false)
        statusText.text = "Loading…"
        bg.execute {
            val arr = try { dir.listFiles() } catch (_: Throwable) { null }
            val result = arr?.filter { hidden || !it.name.startsWith(".") }
                ?.map { Entry(it, it.isDirectory, if (it.isDirectory) 0 else it.length(), it.lastModified()) }
            ui.post {
                if (myGen != gen) return@post              // user already moved on
                all = result ?: emptyList()
                showEntries(focusName, forceContentFocus)
                if (result == null) {
                    emptyText.text = "Cannot read this folder.\nCheck the storage permission, or the drive may have been removed."
                    emptyText.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun sorted(src: List<Entry>): List<Entry> {
        val mode = prefs.getInt("sort", 0)
        val byName = Comparator<Entry> { a, b -> Util.compareNames(a.file.name, b.file.name) }
        val c: Comparator<Entry> = when (mode) {
            1 -> byName.reversed()
            2 -> compareByDescending { it.mtime }
            3 -> compareBy { it.mtime }
            4 -> compareByDescending { it.size }
            5 -> compareBy { it.size }
            6 -> compareBy<Entry> { Util.ext(it.file.name) }.then(byName)
            else -> byName
        }
        // Folders always stay on top.
        return src.sortedWith(compareByDescending<Entry> { it.isDir }.then(c))
    }

    /** Puts the loaded files on screen and the cursor on the right one. */
    private fun showEntries(focusName: String?, forceContentFocus: Boolean = false) {
        // If the cursor was in the files (not in the left panel) before the list changed, keep it there afterwards.
        val keepInContent = !sideList.hasFocus() && !selectTool.isFocused && !iconViewFocused()
        val items = if (searchMode) all else sorted(all)
        adapter.items = items
        adapter.selected = selected
        adapter.notifyDataSetChanged()
        buildCrumbs(items.size)
        emptyText.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        if (items.isEmpty()) emptyText.text = if (searchMode) "Nothing found" else "This folder is empty"
        // Put the cursor on the item we came from; otherwise stay at the same place in the list.
        val named = if (focusName != null) items.indexOfFirst { it.file.name == focusName } else -1
        lastPos = if (named >= 0) named else if (focusName != null) 0 else lastPos.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        updateFree()
        updateStatus()
        updateButtons()
        if (items.isNotEmpty()) {
            list.scrollToPosition(lastPos)
            if (forceContentFocus || keepInContent) focusRow(lastPos, 0, true)
        } else if (forceContentFocus || keepInContent) emptyText.requestFocus()
    }

    /** True while the cursor is on the View button, so switching the view does not pull it away. */
    private fun iconViewFocused() = iconView.isFocused || (iconView.parent as? View)?.isFocused == true

    /** Puts the cursor on a file; retries a few times because rows appear a moment after loading. */
    private fun focusRow(idx: Int, attempt: Int, force: Boolean = false) {
        val v = list.findViewHolderForAdapterPosition(idx)?.itemView
        if (v != null) { if (force || !sideList.hasFocus() || firstFocus) { v.requestFocus(); firstFocus = false }; return }
        if (attempt == 0) list.scrollToPosition(idx)
        if (attempt < 12) ui.postDelayed({ focusRow(idx, attempt + 1, force) }, 50) else if (force) list.requestFocus()
    }

    /** Runs an action on the ticked items, or on the item under the cursor if nothing is ticked. */
    private fun withTargets(block: (List<File>) -> Unit) {
        val files = if (selected.isNotEmpty()) selected.map { File(it) }
                    else adapter.items.getOrNull(lastPos)?.let { listOf(it.file) } ?: emptyList()
        if (files.isEmpty()) { Util.toast(this, "Select a file or folder first"); return }
        block(files)
    }

    /** Everything that is about the open folder rather than about one file. */
    private fun moreMenu() {
        val hidden = prefs.getBoolean("hidden", false)
        Ui.menu(this, titleText.text.toString(), listOf(
            Act("Select all", R.drawable.ic_selectall) { selectAll() },
            Act("Refresh", R.drawable.ic_refresh) { if (searchMode && libMode != null) openLibrary(libMode!!) else if (searchMode) runSearch(searchQuery) else reload(null) },
            Act(if (hidden) "Hide hidden files" else "Show hidden files", R.drawable.ic_eye) { toggleHidden() },
            Act("Folder properties", R.drawable.ic_info) { properties(listOf(cwd)) },
            Act("Apps", R.drawable.ic_apps) { openChild(Intent(this, AppsActivity::class.java)) },
            Act("Network", R.drawable.ic_cloud) { openChild(Intent(this, com.mbclone.tvfm.remote.RemoteHomeActivity::class.java)) },
            Act("Trash", R.drawable.ic_delete) { openChild(Intent(this, TrashActivity::class.java)) },
            Act("Settings", R.drawable.ic_settings) { openChild(Intent(this, SettingsActivity::class.java)) }))
    }

    /** The "New" button: a folder or an empty text file. */
    private fun addMenu() {
        Ui.menu(this, "Create", listOf(Act("New folder", R.drawable.ic_newfolder) { newFolder() }, Act("New text file", R.drawable.ic_doc) { newTextFile() }))
    }

    private fun newTextFile() {
        if (searchMode) { Util.toast(this, "Open a real folder first"); return }
        input("New text file", "notes.txt", "Create", true) { n0 ->
            val n = n0.trim()
            if (badName(n)) { Util.toast(this, "That name is not allowed"); return@input }
            ensureWritable(cwd) {
                val f = File(cwd, n)
                if (f.exists()) Util.toast(this, "An item with that name already exists")
                else try { Fs.openOut(this, f).close(); reload(n) } catch (e: Throwable) { Util.toast(this, "Could not create the file: " + Ops.explain(e)) }
            }
        }
    }

    /** Redraws the rows after ticking or copying, keeping the cursor where it was. */
    private fun refreshList() {
        val keep = !sideList.hasFocus() && !selectTool.isFocused
        adapter.selected = selected
        adapter.notifyDataSetChanged()
        updateStatus()
        if (keep && adapter.items.isNotEmpty()) focusRow(lastPos.coerceIn(0, adapter.items.size - 1), 0, true)
    }

    /** Phone only: free space of the open drive (a TV shows it in the side panel). */
    private fun updateFree() {
        val text = freeText ?: return
        try {
            val s = android.os.StatFs(cwd.path)
            usage?.progress = ((s.totalBytes - s.availableBytes) * 1000 / s.totalBytes.coerceAtLeast(1)).toInt()
            text.text = Util.size(s.availableBytes) + " free"
        } catch (_: Throwable) { text.text = ""; usage?.progress = 0 }
    }

    /** The short line next to the title. */
    private fun updateStatus() {
        val n = adapter.items.size
        statusText.text = when {
            selected.isNotEmpty() -> "${selected.size} of $n selected"
            clip.isNotEmpty() -> "${clip.size} ready to ${if (clipCut) "move" else "copy"}"
            else -> if (n == 1) "1 item" else "$n items"
        }
    }

    /** Shows or hides Paste, marks Select while it is on, and refreshes the action buttons. */
    private fun updateButtons() {
        updateActionBar()
        pasteTool.visibility = if (clip.isNotEmpty() && !searchMode) View.VISIBLE else View.GONE
        selectTool.isSelected = selectMode || selected.isNotEmpty()
        updatePane()
    }

    /** Shows or hides files whose names start with a dot. */
    private fun toggleHidden() {
        prefs.edit().putBoolean("hidden", !prefs.getBoolean("hidden", false)).apply()
        if (!searchMode) reload(null)
    }

    /** Turns ticking on or off. */
    private fun toggleSelectMode() {
        selectMode = !selectMode
        if (!selectMode) selected.clear()
        refreshList(); updateButtons()
        if (selectMode && adapter.items.isNotEmpty()) focusFiles()
    }

    private fun sortDialog() {
        val names = arrayOf("Name (A to Z)", "Name (Z to A)", "Newest first", "Oldest first", "Largest first", "Smallest first", "Type")
        AlertDialog.Builder(this, R.style.DialogTheme).setTitle("Sort by")
            .setSingleChoiceItems(names, prefs.getInt("sort", 0)) { d, which ->
                prefs.edit().putInt("sort", which).apply(); d.dismiss()
                showEntries(null)
            }.showTv()
    }

    // =====================================================================================
    // Search
    // =====================================================================================

    private fun searchDialog() {
        input("Search in ${cwd.name.ifEmpty { "/" }}", "", "Search") { q ->
            if (q.isBlank()) return@input
            gen++
            libMode = null; viewTitle = null; selected.clear()
            searchQuery = q.trim()
            runSearch(searchQuery)
        }
    }

    private fun runSearch(queryText: String, restore: BrowserSnapshot? = null) {
        val myGen = ++gen
        val base = cwd
        val hidden = prefs.getBoolean("hidden", false)
        searchMode = true; searchQuery = queryText.trim()
        all = emptyList(); showEntries(null); statusText.text = "Searching…"
        val query = searchQuery
        bg.execute {
            val found = ArrayList<Entry>()
            fun walk(dir: File) {
                if (myGen != gen || found.size >= 2000) return
                val kids = try { dir.listFiles() } catch (_: Throwable) { null } ?: return
                for (file in kids) {
                    if (myGen != gen || found.size >= 2000) return
                    if (!hidden && file.name.startsWith(".")) continue
                    if (file.name.contains(query, true))
                        found.add(Entry(file, file.isDirectory, if (file.isDirectory) 0 else file.length(), file.lastModified(), file.parent))
                    if (file.isDirectory && !Ops.isLink(file)) walk(file)
                }
            }
            walk(base)
            ui.post { if (myGen == gen) {
                all = found
                showEntries(null)
                statusText.text = "${found.size} results in ${base.name.ifEmpty { "Storage" }}"
                // Restore the previous search cursor only after its results have finished loading.
                restore?.let { restoreCursor(it) }
            } }
        }
    }

    // =====================================================================================
    // Clicking and the actions menu
    // =====================================================================================

    private fun onEntryClick(e: Entry) {
        if (selectMode || selected.isNotEmpty()) { toggleSelect(e); return }
        if (e.isDir) {
            exitSearch(); go(e.file, null)
            return
        }
        when (Util.kindOf(e.file, false)) {
            Kind.IMAGE -> {
                val imgs = adapter.items.filter { !it.isDir && Util.kindOf(it.file, false) == Kind.IMAGE }.map { it.file.path }
                openChild(Intent(this, ImageViewerActivity::class.java)
                    .putStringArrayListExtra("paths", ArrayList(imgs)).putExtra("index", imgs.indexOf(e.file.path).coerceAtLeast(0)))
            }
            Kind.VIDEO, Kind.AUDIO -> {
                val kind = Util.kindOf(e.file, false)
                val same = adapter.items.filter { !it.isDir && Util.kindOf(it.file, false) == kind }.map { it.file.path }
                openChild(Intent(this, PlayerActivity::class.java)
                    .putStringArrayListExtra("paths", ArrayList(same)).putExtra("index", same.indexOf(e.file.path).coerceAtLeast(0)))
            }
            Kind.ARCHIVE -> if (Archives.isArchive(e.file.name)) extractDialog(e.file) else Util.open(this, e.file)
            Kind.DOC -> if (Util.ext(e.file.name) == "pdf") openChild(Intent(this, PdfViewerActivity::class.java).putExtra("path", e.file.path))
                else if (Office.kindOf(e.file.name) != null) openChild(Intent(this, OfficeActivity::class.java).putExtra("path", e.file.path))
                else if (Util.ext(e.file.name) in setOf("txt", "log", "json", "xml", "srt", "csv", "html", "md", "ini", "conf", "cfg", "properties", "sh", "m3u"))
                openChild(Intent(this, TextEditorActivity::class.java).putExtra("path", e.file.path))
                else Util.open(this, e.file)
            else -> Util.open(this, e.file)
        }
    }

    private fun toggleSelect(e: Entry) {
        if (!selected.add(e.file.path)) selected.remove(e.file.path)
        refreshList(); updateButtons()
    }
    /** The files an action applies to: all ticked ones, or just the one under the cursor. */
    private fun targets(e: Entry): List<File> =
        if (selected.isNotEmpty()) selected.map { File(it) } else listOf(e.file)

    /** The full list of actions for a file or for the ticked items. */
    private fun showActions(e: Entry) {
        val t = targets(e)
        val single = t.size == 1
        val f = t[0]
        val kind = Util.kindOf(f, f.isDirectory)
        val acts = ArrayList<Act>()
        fun add(l: String, icon: Int, danger: Boolean = false, a: () -> Unit) { acts.add(Act(l, icon, danger, run = a)) }
        if (single && selected.isEmpty()) add(if (kind == Kind.APK) "Install" else "Open", R.drawable.ic_open) { onEntryClick(e) }
        if (clip.isNotEmpty() && e.isDir && single && selected.isEmpty()) add("Paste in this folder", R.drawable.ic_paste) { paste(e.file) }
        add("Copy", R.drawable.ic_copy) { setClip(t, false) }
        add("Move", R.drawable.ic_cut) { setClip(t, true) }
        if (single) add("Rename", R.drawable.ic_edit) { renameDialog(f) }
        add("Delete", R.drawable.ic_delete, true) { confirmDelete(t) }
        if (single) add(if (Library.isFav(this, f)) "Remove favorite" else "Add to favorites", R.drawable.ic_star) { toggleFavorite(f) }
        add(if (selected.contains(e.file.path)) "Untick" else "Select", R.drawable.ic_checkbox) { selectMode = true; toggleSelect(e) }
        if (single && Archives.isArchive(f.name)) add("Extract or view", R.drawable.ic_zip) { extractDialog(f) }
        add("Make ZIP", R.drawable.ic_zip) { zipDialog(t) }
        if (single && kind == Kind.VIDEO) add("Edit video", R.drawable.ic_movie) { openChild(Intent(this, VideoEditorActivity::class.java).putExtra("path", f.path)) }
        if (single && kind == Kind.IMAGE) add("Edit photo", R.drawable.ic_image) { openChild(Intent(this, PhotoEditorActivity::class.java).putExtra("path", f.path)) }
        if (searchMode && single) add("Show in folder", R.drawable.ic_folder_line) { exitSearch(); selected.clear(); f.parentFile?.let { go(it, f.name) } }
        if (t.any { it.isFile }) add("Share", R.drawable.ic_share) { Util.share(this, t) }
        add("Properties", R.drawable.ic_info) { properties(t) }
        Ui.menu(this, if (single) f.name else "${t.size} items", acts, if (compact && single) factCard(f, kind) else null)
    }

    /** Phone: the preview and facts of a file, shown above its actions. A TV has these in the details panel. */
    private fun factCard(f: File, kind: Kind): View = FactCard(this).also { card ->
        val lines = listOf(if (kind == Kind.FOLDER) "Folder" else "${Util.ext(f.name).uppercase().ifEmpty { "File" }}   ·   ${Util.size(f.length())}", Util.date(f.lastModified()))
        card.icon(FileIcons.big(this, f, kind == Kind.FOLDER)); card.text(lines)
        paneBg.execute {
            val more = try { FileFacts.read(this, f, kind) } catch (_: Throwable) { FileFacts.None }
            ui.post { card.text(lines + more.lines); more.picture?.let { card.picture(it) }; more.icon?.let { card.icon(it) } }
        }
    }

    override fun onKeyDown(code: Int, ev: KeyEvent): Boolean {
        // MENU / INFO on the remote = actions for the file under the cursor.
        if ((code == KeyEvent.KEYCODE_MENU || code == KeyEvent.KEYCODE_INFO) && (list.hasFocus() || pane?.hasFocus() == true)) {
            adapter.items.getOrNull(lastPos)?.let { showActions(it) }; return true
        }
        return super.onKeyDown(code, ev)
    }

    // =====================================================================================
    // Copy / cut / paste
    // =====================================================================================

    /** Remembers files to copy or move; Paste finishes the job in another folder. */
    private fun setClip(files: List<File>, cut: Boolean) {
        clip = files; clipCut = cut
        com.mbclone.tvfm.remote.AppClip.files = files          // so the Network screen can upload them
        selected.clear(); selectMode = false
        refreshList(); updateButtons()
        Util.toast(this, "Now open the other folder and choose Paste")
    }

    /** Checks the destination, the free space and name clashes, and then copies or moves. */
    private fun paste(dest: File = cwd) {
        if (clip.isEmpty()) { Util.toast(this, "Nothing copied yet. Choose Copy or Move on a file first."); return }
        if (opRunning) { Util.toast(this, "Another operation is still running"); return }
        if (searchMode && dest == cwd) { Util.toast(this, "Open a real folder first, then paste"); return }
        val sources = clip.filter { it.exists() }
        if (sources.isEmpty()) { Util.toast(this, "The copied items no longer exist"); clip = emptyList(); updateButtons(); return }
        val move = clipCut

        // 1) Can we write to the destination at all? If not, guide the user (permission or drive grant).
        ensureWritable(dest) {
            // 2) Does it fit? (A move inside one drive is just a rename and needs no space.)
            val sameVolume = Volumes.of(this, dest)?.root == Volumes.of(this, sources[0])?.root
            if (!(move && sameVolume)) {
                // Adding up a big folder takes a while, so the screen must not wait for it.
                statusText.text = "Checking the size…"
                bg.execute {
                    val need = sources.sumOf { Ops.sizeOf(it) }; val free = Ops.freeSpace(dest)
                    ui.post {
                        updateStatus()
                        if (isDestroyed) return@post
                        if (need <= free) checkClashes(sources, dest, move)
                        else AlertDialog.Builder(this, R.style.DialogTheme).setTitle("Not enough space")
                            .setMessage("Need ${Util.size(need)} but only ${Util.size(free)} is free on the destination.")
                            .setPositiveButton("OK", null).showTv()
                    }
                }
            } else checkClashes(sources, dest, move)
        }
    }

    /** Asks what to do when files with the same names are already there, then starts the transfer. */
    private fun checkClashes(sources: List<File>, dest: File, move: Boolean) {
        val clashes = sources.filter { s ->
            val t = File(dest, s.name)
            t.exists() && s.canonicalPath != t.canonicalPath
        }
        if (clashes.isEmpty()) { startTransfer(sources, dest, move, Conflict.KEEP_BOTH); return }
        AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(if (clashes.size == 1) "This name already exists here" else "${clashes.size} names already exist here")
            .setMessage(clashes.take(6).joinToString("\n") { it.name } + if (clashes.size > 6) "\n…" else "")
            .setPositiveButton("Keep both") { _, _ -> startTransfer(sources, dest, move, Conflict.KEEP_BOTH) }
            .setNeutralButton("Replace") { _, _ -> startTransfer(sources, dest, move, Conflict.REPLACE) }
            .setNegativeButton("Skip") { _, _ -> startTransfer(sources, dest, move, Conflict.SKIP) }
            .showTv()
    }

    private fun startTransfer(src: List<File>, dest: File, move: Boolean, policy: Conflict) {
        runOp(if (move) "Moving" else "Copying") { ops -> ops.transfer(src, dest, move, policy) }
        if (move) { clip = emptyList(); updateButtons() }
    }

    /**
     * Makes sure we can write into [dir]. If the plain way fails on a USB/SD drive, asks the user once
     * for a folder grant for that drive through the system picker, then continues with [then].
     */
    private fun ensureWritable(dir: File, then: () -> Unit) {
        if (Fs.canWrite(this, dir)) { then(); return }
        val vol = Volumes.of(this, dir)
        if (vol != null && vol.removable) {
            val picker = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            if (Build.VERSION.SDK_INT >= 26) {
                picker.putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                    DocumentsContract.buildRootUri("com.android.externalstorage.documents", vol.root.name))
            }
            if (picker.resolveActivity(packageManager) == null) {
                AlertDialog.Builder(this, R.style.DialogTheme).setTitle("Cannot write to ${vol.label}")
                    .setMessage("Android blocks writing to this drive and this device has no folder picker to allow it.\n" +
                            "Try formatting the drive as exFAT/NTFS, or give the app 'All files access'.")
                    .setPositiveButton("OK", null).showTv()
                return
            }
            AlertDialog.Builder(this, R.style.DialogTheme).setTitle("Allow writing to ${vol.label}")
                .setMessage("Android needs your permission to write to this drive.\nOn the next screen, open the drive " +
                        "(top of the list), then choose \"Use this folder\" / \"Allow\" at the very top level of the drive.")
                .setPositiveButton("Continue") { _, _ ->
                    pendingAfterGrant = then; pendingDrive = vol
                    try { startActivityForResult(picker, REQ_TREE) } catch (_: Throwable) { Util.toast(this, "Cannot open the folder picker") }
                }
                .setNegativeButton("Cancel", null).showTv()
        } else {
            AlertDialog.Builder(this, R.style.DialogTheme).setTitle("Cannot write here")
                .setMessage("${dir.path}\nis read-only for this app. Check that the storage permission is allowed.")
                .setPositiveButton("OK", null).showTv()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == REQ_TREE) {
            val uri = data?.data
            val then = pendingAfterGrant
            pendingAfterGrant = null
            if (res != RESULT_OK || uri == null) return
            val vol = pendingDrive ?: Volumes.of(this, cwd) ?: return
            pendingDrive = null
            if (!Fs.isTreeRoot(uri)) {
                Util.toast(this, "Please choose the very top of the drive, not a subfolder"); return
            }
            val picked = DocumentsContract.getTreeDocumentId(uri).substringBefore(':')
            if (!picked.equals(vol.root.name, true) && vol.root.name.contains('-')) {
                Util.toast(this, "That is a different drive. Please choose ${vol.label}"); return
            }
            Fs.saveGrant(this, vol.root, uri)
            then?.invoke()
        }
    }

    // =====================================================================================
    // Running an operation with a progress window
    // =====================================================================================

    private fun runOp(title: String, work: (Ops) -> Unit) {
        if (opRunning) return
        opRunning = true
        val st = OpState().also { it.title = title }
        val ops = Ops(applicationContext, st)

        // Progress window
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(12), dp(24), dp(4)) }
        val cur = TextView(this).apply {
            textSize = 16f; setTextColor(tint(R.color.text)); maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; progressDrawable = getDrawable(R.drawable.bar_usage) }
        val stat = TextView(this).apply { textSize = 14f; setTextColor(tint(R.color.text_dim)) }
        box.addView(cur)
        box.addView(bar, LinearLayout.LayoutParams(-1, dp(8)).apply { topMargin = dp(10); bottomMargin = dp(6) })
        box.addView(stat)
        val dlg = AlertDialog.Builder(this, R.style.DialogTheme).setTitle(title).setView(box).setCancelable(false)
            .setNegativeButton("Cancel", null).create()
        dlg.show(); Glass.frost(dlg)
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            st.cancelled = true
            (it as TextView).text = "Cancelling…"; it.isEnabled = false
        }

        try {
            val svc = Intent(this, OpService::class.java).putExtra("text", "$title…")
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(svc) else startService(svc)
        } catch (_: Throwable) { }

        val t0 = SystemClock.elapsedRealtime()
        ops.onTick = {
            ui.post {
                val total = st.totalBytes.coerceAtLeast(1)
                bar.progress = (st.doneBytes * 1000 / total).toInt().coerceIn(0, 1000)
                cur.text = st.current
                val secs = ((SystemClock.elapsedRealtime() - t0) / 1000.0).coerceAtLeast(0.5)
                val speed = st.doneBytes / secs
                val left = if (speed > 1 && st.totalBytes > st.doneBytes) ((st.totalBytes - st.doneBytes) / speed).toLong() else 0
                stat.text = "${Util.size(st.doneBytes)} of ${Util.size(st.totalBytes)}  •  ${Util.size(speed.toLong())}/s" +
                        (if (left > 0) "  •  ${left / 60}:${"%02d".format(left % 60)} left" else "") +
                        (if (st.errors.isNotEmpty()) "  •  ${st.errors.size} problem(s)" else "")
            }
        }

        Thread {
            var fatal: Throwable? = null
            try { work(ops) } catch (e: CancelledException) { } catch (e: Throwable) { fatal = e }
            ops.rescan()
            ui.post {
                dlg.dismiss(); opRunning = false
                try { stopService(Intent(this, OpService::class.java)) } catch (_: Throwable) { }
                if (fatal != null) st.errors.add(fatal.message ?: fatal.javaClass.simpleName)
                selected.clear(); selectMode = false
                if (!isFinishing) {
                    if (searchMode && libMode != null) openLibrary(libMode!!)
                    else if (searchMode && searchQuery.isNotBlank()) runSearch(searchQuery)
                    else { searchMode = false; reload(null) }
                    refreshLibCounts()
                }
                when {
                    st.cancelled -> Util.toast(this, "Cancelled" + if (st.errors.isNotEmpty()) " (${st.errors.size} problem(s))" else "")
                    st.errors.isNotEmpty() -> showErrors(title, st)
                    else -> Util.toast(this, "$title finished")
                }
            }
        }.start()
    }

    private fun showErrors(title: String, st: OpState) {
        val shown = st.errors.take(25).joinToString("\n\n") + if (st.errors.size > 25) "\n\n…and ${st.errors.size - 25} more" else ""
        AlertDialog.Builder(this, R.style.DialogTheme).setTitle("$title: ${st.errors.size} problem(s)")
            .setMessage(shown).setPositiveButton("OK", null).showTv()
    }

    // =====================================================================================
    // Delete, rename, new folder, zip, properties
    // =====================================================================================

    private fun confirmDelete(files: List<File>) {
        AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(if (files.size == 1) "Delete this item?" else "Delete ${files.size} items?")
            .setMessage(files.take(8).joinToString("\n") { it.name } + (if (files.size > 8) "\n…" else ""))
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Move to Trash") { _, _ -> toTrash(files) }
            .setNeutralButton("Delete forever") { _, _ -> deleteForever(files) }
            .showTv()
    }

    private fun deleteForever(files: List<File>) {
        ensureWritable(files[0].parentFile ?: cwd) { runOp("Deleting") { ops -> ops.delete(files) } }
    }

    /** Recycle bin: an instant move into a hidden folder on the same drive. Offers a real delete if that is impossible. */
    private fun toTrash(files: List<File>) {
        bg.execute {
            val failed = files.filter { !Trash.put(this, it) }
            ui.post {
                selected.clear(); selectMode = false
                // Stay in the same folder, search or library view; just drop what is gone.
                all = all.filter { it.file.exists() }
                showEntries(null); refreshLibCounts()
                if (failed.isEmpty()) Util.toast(this, "Moved to Trash")
                else AlertDialog.Builder(this, R.style.DialogTheme).setTitle("Cannot use the Trash for ${failed.size} item(s)")
                    .setMessage("Delete them forever instead?")
                    .setNegativeButton("No", null)
                    .setPositiveButton("Delete forever") { _, _ -> deleteForever(failed) }.showTv(careful = true)
            }
        }
    }

    private fun input(title: String, initial: String, okLabel: String, selectBase: Boolean = false, done: (String) -> Unit) =
        askText(this, title, initial, okLabel, baseOnly = selectBase, done = done)

    private fun badName(n: String) = n.isBlank() || n.contains('/') || n == "." || n == ".."

    private fun renameDialog(f: File) {
        input("Rename", f.name, "Rename", true) { n0 ->
            val n = n0.trim()
            when {
                n == f.name -> {}
                badName(n) -> Util.toast(this, "That name is not allowed")
                File(f.parentFile, n).exists() -> Util.toast(this, "An item with that name already exists")
                else -> {
                    if (Fs.rename(this, f, n)) {
                        android.media.MediaScannerConnection.scanFile(this, arrayOf(f.path, File(f.parentFile, n).path), null, null)
                        selected.clear(); exitSearch(); reload(n)
                    } else Util.toast(this, "Could not rename (permission, or the drive does not accept this name)")
                }
            }
        }
    }

    private fun newFolder() {
        if (searchMode) { Util.toast(this, "Open a real folder first"); return }
        input("New folder", "New folder", "Create") { n0 ->
            val n = n0.trim()
            if (badName(n)) { Util.toast(this, "That name is not allowed"); return@input }
            ensureWritable(cwd) {
                val f = File(cwd, n)
                if (f.exists()) Util.toast(this, "An item with that name already exists")
                else if (Fs.mkdirs(this, f)) reload(n) else Util.toast(this, "Could not create the folder")
            }
        }
    }

    private fun zipDialog(files: List<File>) {
        val base = if (files.size == 1) files[0].nameWithoutExtension.ifEmpty { files[0].name } else "Archive"
        input("Create ZIP named", "$base.zip", "Create", true) { n0 ->
            var n = n0.trim()
            if (badName(n)) { Util.toast(this, "That name is not allowed"); return@input }
            if (!n.endsWith(".zip", true)) n += ".zip"
            val dir = files[0].parentFile ?: cwd
            ensureWritable(dir) {
                val out = Ops.uniqueName(dir, n, false)
                runOp("Compressing") { ops -> ops.zip(files, out) }
            }
        }
    }

    /** Archive menu: extract everything into a new folder, or just look inside. Works for ZIP, RAR, 7z, TAR, GZ... */
    private fun extractDialog(arc: File) {
        AlertDialog.Builder(this, R.style.DialogTheme).setTitle(arc.name)
            .setItems(arrayOf("Extract to a new folder", "View contents", "Cancel")) { _, i ->
                when (i) { 0 -> askPasswordThen(arc) { pw -> doExtract(arc, pw) }; 1 -> askPasswordThen(arc) { pw -> viewContents(arc, pw) } }
            }.showTv()
    }

    /** Asks for the password only when the archive really is protected. */
    private fun askPasswordThen(arc: File, go: (String?) -> Unit) {
        bg.execute {
            val need = Archives.needsPassword(arc)
            ui.post { if (need) input("Password for ${arc.name}", "", "OK") { go(it) } else go(null) }
        }
    }

    private fun doExtract(arc: File, pw: String?) {
        val dir = arc.parentFile ?: cwd
        ensureWritable(dir) {
            val out = Ops.uniqueName(dir, Archives.baseName(arc.name), true)
            runOp("Extracting") { ops ->
                try { Archives.extract(ops, ops.state, arc, out, pw) }
                catch (e: Throwable) { Fs.delete(applicationContext, out); throw e }       // never leave a half-extracted folder
            }
        }
    }

    private fun viewContents(arc: File, pw: String?) {
        bg.execute {
            val res = try { Archives.list(arc, pw) } catch (e: Throwable) { ui.post { Util.toast(this, Ops.explain(e)) }; return@execute }
            ui.post {
                val total = res.filter { !it.isDir }.sumOf { maxOf(it.size, 0) }
                val lines = res.take(400).joinToString("\n") { (if (it.isDir) "[folder] " else "") + it.name + (if (!it.isDir && it.size >= 0) "   (" + Util.size(it.size) + ")" else "") }
                val tv = TextView(this).apply { text = lines + (if (res.size > 400) "\n…and ${res.size - 400} more" else ""); textSize = 13f
                    setTextColor(tint(R.color.text)); setPadding(dp(20), dp(10), dp(20), dp(10)); isFocusable = true }
                val sv = ScrollView(this).apply { addView(tv) }
                AlertDialog.Builder(this, R.style.DialogTheme).setTitle("${res.size} item(s), ${Util.size(total)} unpacked").setView(sv)
                    .setPositiveButton("Extract") { _, _ -> doExtract(arc, pw) }.setNegativeButton("Close", null).showTv()
            }
        }
    }

    private fun properties(files: List<File>) {
        val tv = TextView(this).apply {
            textSize = 16f; setTextColor(tint(R.color.text)); setPadding(dp(24), dp(12), dp(24), dp(8))
        }
        val head = if (files.size == 1) {
            val f = files[0]
            "Name: ${f.name}\nLocation: ${f.parent}\nType: ${if (f.isDirectory) "Folder" else Util.ext(f.name).uppercase().ifEmpty { "File" }}\n" +
                    "Modified: ${Util.date(f.lastModified())}\n"
        } else "${files.size} items selected\n"
        tv.text = head + "Size: calculating…"
        val dlg = AlertDialog.Builder(this, R.style.DialogTheme).setTitle("Properties").setView(tv)
            .setPositiveButton("OK", null).showTv()
        bg.execute {
            var n = 0; var folders = 0
            fun count(f: File) { if (f.isDirectory) { folders++; f.listFiles()?.forEach { if (!Ops.isLink(it)) count(it) } } else n++ }
            files.forEach { count(it) }
            val size = files.sumOf { Ops.sizeOf(it) }
            ui.post { if (dlg.isShowing) tv.text = head + "Size: ${Util.size(size)} ($size bytes)\nContains: $n file(s), $folders folder(s)" }
        }
    }
}
