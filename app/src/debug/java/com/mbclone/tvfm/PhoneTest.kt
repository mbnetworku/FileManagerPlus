package com.mbclone.tvfm

import android.app.Activity
import android.app.ActivityOptions
import android.app.Application
import android.app.Instrumentation
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inspector.WindowInspector
import android.widget.TextView
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Uses the touch layout like a person with a phone would, on a display of phone size that exists only in memory, so
 * nothing appears on the TV. It taps, swipes, drags and pinches, checks the results, and saves pictures of the screens
 * in MBFM_Test/phone-shots. It only works inside MBFM_Test/phone, which it makes itself.
 *
 * Run: adb shell am instrument -w --no-hidden-api-checks -e part files com.mbclone.tvfilemanager.debug/com.mbclone.tvfm.PhoneTest
 * Parts: files, screens, viewers, photo, video, or all.
 */
class PhoneTest : Instrumentation() {
    private val log = StringBuilder()
    private var failed = 0
    private var part = "all"
    private lateinit var ctx: Context
    private lateinit var display: VirtualDisplay
    private lateinit var reader: ImageReader
    private var last: Image? = null
    private val base = File(Environment.getExternalStorageDirectory(), "MBFM_Test")
    private val dir = File(base, "phone")
    private val shots = File(base, "phone-shots")
    private val main = Handler(Looper.getMainLooper())
    private var front: Activity? = null
    private var noTouchMode = false
    private var wide = 1080; private var high = 2340; private val dpi = 420
    private val d get() = dpi / 160f

    override fun onCreate(args: Bundle?) { super.onCreate(args); part = args?.getString("part") ?: "all"; start() }

    /** Prepares the display and the sample files, runs the chosen parts, and puts the setting back. */
    override fun onStart() {
        ctx = targetContext
        dir.mkdirs(); shots.mkdirs()
        val prefs = ctx.getSharedPreferences("main", Context.MODE_PRIVATE)
        prefs.edit().putString("device", Device.AUTO).putBoolean("grid", false).commit()
        // Pretend that the detection found a phone; everything after that is the app's normal way.
        Device::class.java.getDeclaredField("detected").apply { isAccessible = true }.set(null, false)
        // Android lets only the shell open screens on a display in memory; this lends that one right to the test while it runs.
        getUiAutomation(android.app.UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES).adoptShellPermissionIdentity("android.permission.INTERNAL_SYSTEM_WINDOW")
        watchActivities()
        reader = ImageReader.newInstance(wide, high, PixelFormat.RGBA_8888, 3)
        reader.setOnImageAvailableListener({ r -> r.acquireLatestImage()?.let { i -> synchronized(this) { last?.close(); last = i } } }, main)
        display = (ctx.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).createVirtualDisplay("phone", wide, high, dpi, reader.surface, DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY)
        samples()
        fun run(name: String, block: () -> Unit) { if (part == "all" || part == name) try { block() } catch (e: Throwable) { failed++; say("FAIL $name stopped: $e at ${e.stackTrace.firstOrNull { it.className.contains("PhoneTest") }}"); shot("stopped-$name") } }
        run("files") { files() }; run("screens") { screens() }; run("viewers") { viewers() }; run("photo") { photo() }; run("video") { video() }
        prefs.edit().remove("device").remove("last").commit()
        // Close the screens before the display goes away, so that the TV keeps showing what it showed before.
        ui { front?.finishAndRemoveTask() }; rest(600); display.release()
        say(if (failed == 0) "ALL PASSED" else "$failed FAILED")
        finish(if (failed == 0) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply { putString("stream", "\n$log\n") })
    }

    private fun say(s: String) { log.append(s).append('\n'); File(shots, "log-$part.txt").writeText(log.toString()) }
    private fun check(name: String, ok: Boolean, seen: Any? = null) { if (!ok) failed++; say((if (ok) "ok   " else "FAIL ") + name + if (ok || seen == null) "" else ": $seen") }

    /**
     * Puts one window into Android's touch mode, as on a phone, where a tap never leaves a cursor behind. The public
     * call would change the whole TV, so this uses the window's own switch (needs "am instrument --no-hidden-api-checks").
     */
    private fun touchMode(v: View) {
        if (v.isInTouchMode) return
        try {
            val root = v.javaClass.getMethod("getViewRootImpl").invoke(v) ?: return
            root.javaClass.getDeclaredMethod("ensureTouchModeLocally", Boolean::class.javaPrimitiveType).apply { isAccessible = true }.invoke(root, true)
        } catch (e: Throwable) { if (!noTouchMode) { noTouchMode = true; say("NOTE touch mode is not available: $e") } }
    }

    /** Remembers the screen in front, and keeps every window from taking the TV remote away from what is on the TV. */
    private fun watchActivities() {
        (ctx.applicationContext as Application).registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, b: Bundle?) { a.window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) }
            override fun onActivityResumed(a: Activity) { front = a }
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
        main.post(object : Runnable {
            override fun run() {
                WindowInspector.getGlobalWindowViews().forEach { v ->
                    touchMode(v)
                    val lp = v.layoutParams as? WindowManager.LayoutParams ?: return@forEach
                    if (lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0) { lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE; try { v.context.getSystemService(WindowManager::class.java).updateViewLayout(v, lp) } catch (_: Throwable) { } }
                }
                main.postDelayed(this, 15)
            }
        })
    }

    // =====================================================================================
    // Eyes and fingers
    // =====================================================================================

    /** Runs [f] on the app's main thread and returns its answer. */
    private fun <T> ui(f: () -> T): T { var r: Result<T>? = null; runOnMainSync { r = runCatching(f) }; return r!!.getOrThrow() }
    private fun rest(ms: Long = 450) = SystemClock.sleep(ms)

    /** Opens a screen on the phone display. */
    private fun open(c: Class<*>, vararg extra: Pair<String, Any>) {
        val i = Intent(ctx, c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        extra.forEach { (k, v) -> when (v) { is String -> i.putExtra(k, v); is Int -> i.putExtra(k, v); is ArrayList<*> -> @Suppress("UNCHECKED_CAST") i.putStringArrayListExtra(k, v as ArrayList<String>) } }
        front = null
        ctx.startActivity(i, ActivityOptions.makeBasic().setLaunchDisplayId(display.display.displayId).toBundle())
        until("open ${c.simpleName}", 9000) { front?.javaClass == c }
        rest(700)
    }

    /** Waits until something is true. */
    private fun until(what: String, ms: Long = 5000, f: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < end) { if (ui(f)) return true; SystemClock.sleep(60) }
        check(what, false, "did not happen; on screen: ${texts().take(14)}"); return false
    }

    /** The window on top: an open dialog, or the screen itself. */
    private fun top(): View = WindowInspector.getGlobalWindowViews().last { it.visibility == View.VISIBLE && it.width > 0 }
    private fun walk(v: View, out: ArrayList<View>) { if (v.visibility != View.VISIBLE) return; out.add(v); if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i), out) }
    private fun all(): List<View> = ArrayList<View>().also { walk(top(), it) }
    private fun texts(): List<String> = ui { all().mapNotNull { (it as? TextView)?.text?.toString()?.takeIf { t -> t.isNotBlank() } } }
    private fun sees(t: String) = all().any { (it as? TextView)?.text?.contains(t) == true }

    /** Finds a view by its text or its description; [nth] picks one of several. */
    private fun find(t: String, nth: Int = 0): View? = all().filter { v -> (v as? TextView)?.text?.toString()?.trim() == t || v.contentDescription?.toString() == t }.getOrNull(nth)

    /** The middle of a view, inside its window. */
    private fun spot(v: View): Pair<Float, Float> { val r = Rect(); v.getGlobalVisibleRect(r); val p = IntArray(2); v.getLocationInWindow(p); val g = IntArray(2); v.getLocationOnScreen(g); return (r.exactCenterX()) to (r.exactCenterY()) }

    private fun send(root: View, down: Long, action: Int, pts: List<Pair<Float, Float>>) = ui {
        val props = Array(pts.size) { i -> MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER } }
        val at = Array(pts.size) { i -> MotionEvent.PointerCoords().apply { x = pts[i].first; y = pts[i].second; pressure = 1f; size = 1f } }
        val e = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, pts.size, props, at, 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
        root.dispatchTouchEvent(e); e.recycle()
    }

    /** Puts a finger down, moves it through [path] and lifts it; [ms] is how long the whole movement takes. */
    private fun drag(path: List<Pair<Float, Float>>, ms: Long = 220) {
        val root = ui { top() }; val t = SystemClock.uptimeMillis(); val steps = 14
        send(root, t, MotionEvent.ACTION_DOWN, listOf(path[0]))
        for (leg in 1 until path.size) for (i in 1..steps) {
            val k = i / steps.toFloat(); val a = path[leg - 1]; val b = path[leg]
            SystemClock.sleep(ms / steps / (path.size - 1)); send(root, t, MotionEvent.ACTION_MOVE, listOf(a.first + (b.first - a.first) * k to a.second + (b.second - a.second) * k))
        }
        send(root, t, MotionEvent.ACTION_UP, listOf(path.last()))
    }

    private fun tapAt(x: Float, y: Float) { val root = ui { top() }; val t = SystemClock.uptimeMillis(); send(root, t, MotionEvent.ACTION_DOWN, listOf(x to y)); SystemClock.sleep(35); send(root, t, MotionEvent.ACTION_UP, listOf(x to y)) }

    /** Taps the view with this text or description; it must be big enough for a finger. */
    private fun tap(t: String, nth: Int = 0, wait: Long = 500) {
        if (!until("find \"$t\"", 5000) { find(t, nth) != null }) return
        val (p, box) = ui { val v = find(t, nth)!!; var c: View = v; while (!c.isClickable && c.parent is View) c = c.parent as View; spot(v) to (c.width / d to c.height / d) }
        if (!ui { val r = Rect(); find(t, nth)!!.getGlobalVisibleRect(r) }) check("\"$t\" is on the screen", false)
        if (box.first < 36 || box.second < 36) check("\"$t\" is big enough to tap", false, "${box.first.toInt()} x ${box.second.toInt()} dp")
        tapAt(p.first, p.second); rest(wait)
    }

    private fun hold(t: String) { val (x, y) = ui { spot(find(t)!!) }; val root = ui { top() }; val s = SystemClock.uptimeMillis(); send(root, s, MotionEvent.ACTION_DOWN, listOf(x to y)); SystemClock.sleep(750); send(root, s, MotionEvent.ACTION_UP, listOf(x to y)); rest() }

    /** Two fingers moving apart (or together) around the middle of the screen. */
    private fun pinch(from: Float, to: Float) {
        val root = ui { top() }; val cx = wide / 2f; val cy = high / 2f; val t = SystemClock.uptimeMillis()
        fun two(r: Float) = listOf(cx - r to cy, cx + r to cy)
        send(root, t, MotionEvent.ACTION_DOWN, listOf(two(from)[0]))
        send(root, t, MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), two(from))
        for (i in 1..14) { SystemClock.sleep(16); send(root, t, MotionEvent.ACTION_MOVE, two(from + (to - from) * i / 14)) }
        send(root, t, MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), two(to)); send(root, t, MotionEvent.ACTION_UP, listOf(two(to)[0])); rest()
    }

    private fun back() { ui { (front as androidx.activity.ComponentActivity).onBackPressedDispatcher.onBackPressed() }; rest() }
    private fun closeDialog() { val n = ui { WindowInspector.getGlobalWindowViews().size }; if (n > 1) { val h = ui { top().height }; ui { top().dispatchKeyEvent(android.view.KeyEvent(0, 4)); top().dispatchKeyEvent(android.view.KeyEvent(1, 4)) }; rest(); if (h < 0) return } }

    /** Saves what the phone shows, at a third of its size. */
    private fun shot(name: String) {
        rest(350)
        val b = synchronized(this) {
            val p = last?.planes?.get(0) ?: return
            val row = p.rowStride / p.pixelStride; p.buffer.rewind()
            Bitmap.createBitmap(row, last!!.height, Bitmap.Config.ARGB_8888).apply { copyPixelsFromBuffer(p.buffer) }.let { Bitmap.createBitmap(it, 0, 0, last!!.width, last!!.height) }
        }
        val s = Bitmap.createScaledBitmap(b, b.width * 2 / 5, b.height * 2 / 5, true)
        File(shots, "$name.jpg").outputStream().use { s.compress(Bitmap.CompressFormat.JPEG, 88, it) }
    }

    // =====================================================================================
    // Sample files
    // =====================================================================================

    private fun samples() {
        for (i in 1..3) File(dir, "photo $i.jpg").let { f -> if (!f.exists()) f.outputStream().use { o -> picture(i).compress(Bitmap.CompressFormat.JPEG, 90, o) } }
        File(dir, "notes.txt").writeText("Shopping list\nMilk\nBread\nمرحبا\n"); File(dir, "Trip to the mountains").mkdirs(); File(dir, "copied").mkdirs()
        File(dir, "prices.csv").writeText((1..80).joinToString("\n") { r -> (1..14).joinToString(",") { c -> if (r == 1) "Column $c" else "R${r}C$c" } })
        Samples.slides(File(dir, "talk.pptx"))
        val clip = File(dir, "clip.mp4"); if (!clip.exists() && part in listOf("all", "video", "files")) Samples.film(clip)
    }

    /** A colourful landscape picture with a big number. */
    private fun picture(n: Int): Bitmap = Bitmap.createBitmap(1600, 1067, Bitmap.Config.ARGB_8888).also { b ->
        val c = Canvas(b); val p = Paint(1); val sky = intArrayOf(0xFF8EC5F0.toInt(), 0xFFF3C18A.toInt(), 0xFF9AD8C4.toInt())[n - 1]
        c.drawColor(sky); p.color = 0xFF3E6B4F.toInt(); c.drawCircle(400f, 1250f, 700f, p); p.color = 0xFF2F5540.toInt(); c.drawCircle(1200f, 1300f, 650f, p)
        p.color = Color.WHITE; c.drawCircle(1250f, 260f, 110f, p); p.textSize = 220f; p.isFakeBoldText = true; c.drawText("$n", 720f, 560f, p)
    }

    private fun length(f: File) = MediaMetadataRetriever().let { m -> try { m.setDataSource(f.path); m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() } catch (_: Throwable) { -1L } finally { m.release() } }

    // =====================================================================================
    // The tests
    // =====================================================================================

    /** The main screen: list, actions with preview, tiles, places, turning the phone, select, copy and paste. */
    private fun files() {
        open(MainActivity::class.java, "dir" to dir.path)
        until("list shows the photos") { sees("photo 1.jpg") }
        check("the touch layout is used", ui { find("Places") != null }); shot("files-1-list")
        val rows = ui { all().count { it.contentDescription == "Actions" } }; check("every file has an actions button", rows >= 5, rows)
        val names = texts(); val at = names.filter { it in dir.list()!!.toList() }.indexOf("photo 1.jpg")
        tap("Actions", at, 1100); check("the actions show facts about the photo", ui { sees("1600 × 1067") && sees("Rename") }, texts()); shot("files-2-actions"); closeDialog()
        tap("Select"); tap("photo 1.jpg"); tap("photo 2.jpg"); check("two are ticked", ui { sees("2 of") }, texts()); shot("files-3-select")
        tap("Copy"); tap("copied", 0, 900); shot("files-4-paste"); tap("Paste here", 0, 1500)
        until("both files arrive") { File(dir, "copied/photo 1.jpg").exists() && File(dir, "copied/photo 2.jpg").exists() }
        rest(800); closeDialog(); back()
        tap("View"); until("tiles") { sees("photo 3.jpg") }; rest(900); shot("files-5-tiles"); tap("View")
        tap("Places", 0, 900); shot("files-6-places"); check("all places and tools are there", ui { sees("Internal storage") && sees("Downloads") }, texts()); closeDialog()
        turn(true); shot("files-7-sideways"); check("still the touch layout when turned", ui { find("Places") != null }); turn(false)
        tap("More", 0, 700); shot("files-8-more"); closeDialog()
        File(dir, "copied").listFiles()?.forEach { it.delete() }
    }

    /** Turns the phone on its side or back. */
    private fun turn(side: Boolean) {
        wide = if (side) 2340 else 1080; high = if (side) 1080 else 2340
        ui { synchronized(this) { last?.close(); last = null }; val old = reader
            reader = ImageReader.newInstance(wide, high, PixelFormat.RGBA_8888, 3); reader.setOnImageAvailableListener({ r -> r.acquireLatestImage()?.let { i -> synchronized(this) { last?.close(); last = i } } }, main)
            display.resize(wide, high, dpi); display.surface = reader.surface; old.close() }
        rest(1300)
    }

    /** Settings with the device choice, Apps with facts, and the other tools. */
    private fun screens() {
        open(SettingsActivity::class.java); shot("screens-1-settings"); check("settings name the device", ui { sees("Automatic: phone") }, texts())
        tap("Device type"); shot("screens-2-device"); check("three choices", ui { sees("TV with a remote control") && sees("Phone or tablet with touch") && sees("Automatic (found: phone or tablet)") }, texts())
        tap("Phone or tablet with touch"); until("choice is shown") { sees("Phone or tablet") }; check("choice is kept", Device.choice(ctx) == Device.TOUCH)
        tap("Device type"); tap("Automatic (found: phone or tablet)"); check("back to automatic", Device.choice(ctx) == Device.AUTO)
        tap("How to use"); shot("screens-3-help"); closeDialog()
        // Choosing TV rebuilds the open screen for the remote, and choosing Automatic brings the touch layout back.
        tap("Device type"); tap("TV with a remote control", 0, 1800); check("the TV layout is used at once", ui { Device.isTv(front!!) && sees("Details panel") }, texts())
        repeat(6) { if (!ui { sees("Device type") }) { val (x, y) = ui { spot(all().filterIsInstance<RowList>().first()) }; drag(listOf(x to y + 60, x to y - 120), 300); rest() } }
        tap("Device type"); tap("Automatic (found: phone or tablet)", 0, 1800); check("and the touch layout again", ui { !Device.isTv(front!!) && !sees("Details panel") }, texts())
        open(AppsActivity::class.java); until("apps are listed", 9000) { sees("Installed ") }; rest(1500); shot("screens-4-apps")
        val app = ui { all().filterIsInstance<RowList>().first().getChildAt(0).let { r -> ArrayList<View>().also { walk(r, it) }.filterIsInstance<TextView>().first().text.toString() } }
        tap(app, 0, 900); shot("screens-5-app"); check("an app shows its actions", ui { sees("Extract") && sees("App info") && sees("Version") }, texts()); closeDialog()
        open(TrashActivity::class.java); shot("screens-6-trash")
        open(com.mbclone.tvfm.remote.RemoteHomeActivity::class.java); shot("screens-7-network"); tap("Add connection", 0, 800); shot("screens-8-add"); closeDialog()
        open(DuplicatesActivity::class.java, "root" to dir.path); rest(1500); shot("screens-9-duplicates")
        open(TextEditorActivity::class.java, "path" to File(dir, "notes.txt").path); shot("screens-10-text")
    }

    /** Photos, PDF, spreadsheet, slides and Word, moved with fingers. */
    private fun viewers() {
        val x = wide / 2f; val y = high / 2f
        open(ImageViewerActivity::class.java, "paths" to ArrayList((1..3).map { File(dir, "photo $it.jpg").path }), "index" to 0); rest(500)
        fun pan(o: Any): ZoomPan = o.javaClass.getDeclaredField("pan").apply { isAccessible = true }.get(o) as ZoomPan
        drag(listOf(850f to y, 200f to y)); rest(700); check("photo: swipe shows the next one", ui { sees("2 of 3") }, texts())
        drag(listOf(200f to y, 850f to y)); rest(700); check("photo: swipe back", ui { sees("1 of 3") }, texts())
        tapAt(x, y); SystemClock.sleep(70); tapAt(x, y); rest(600); check("photo: double tap zooms", ui { pan(front!!).zoom == 2.5f }, ui { pan(front!!).zoom }); shot("viewers-1-zoom")
        val was = ui { all().filterIsInstance<android.widget.ImageView>().first().translationX }; drag(listOf(300f to y, 700f to y)); rest(200)
        check("photo: drag moves it", ui { all().filterIsInstance<android.widget.ImageView>().first().translationX } > was + 100)
        tapAt(x, y); SystemClock.sleep(70); tapAt(x, y); rest(600); pinch(120f, 420f); val z = ui { pan(front!!).zoom }; check("photo: pinch zooms", z > 1.6f, z)
        pinch(420f, 90f); check("photo: pinch back", ui { pan(front!!).zoom } == 1f, ui { pan(front!!).zoom }); tapAt(x, y); rest(700); check("photo: tap shows the buttons", ui { sees("Slideshow") && sees("Edit") }, texts()); shot("viewers-2-photo")
        val pdf = File(dir, "sample.pdf")
        if (pdf.exists()) {
            open(PdfViewerActivity::class.java, "path" to pdf.path); rest(900); shot("viewers-3-pdf"); drag(listOf(x to 1500f, x to 700f)); rest(900); check("pdf: swipe up turns the page", ui { sees("Page 2 of 3") }, texts())
            tap("Next", 0, 900); check("pdf: Next", ui { sees("Page 3 of 3") }, texts()); tap("Zoom"); check("pdf: Zoom", ui { pan(front!!).zoom == 2f }); shot("viewers-4-pdf-zoom")
        }
        open(OfficeActivity::class.java, "path" to File(dir, "prices.csv").path); rest(700); shot("viewers-5-sheet")
        drag(listOf(900f to 1700f, 250f to 700f), 350); rest(1200); shot("viewers-6-sheet-moved"); tapAt(600f, 1500f); rest(300)
        val cell = texts().firstOrNull { Regex("[A-Z]+\\d+:.*").matches(it) } ?: ""; check("sheet: scrolled and a cell can be tapped", (Regex("R(\\d+)C(\\d+)").find(cell)?.groupValues?.let { it[1].toInt() > 20 && it[2].toInt() > 2 }) == true, cell)
        open(OfficeActivity::class.java, "path" to File(dir, "talk.pptx").path); rest(600); shot("viewers-7-slides"); drag(listOf(850f to y, 200f to y)); rest(500); check("slides: swipe shows the next one", ui { sees("Slide 2 of 3") }, texts())
        if (File(dir, "sample.docx").exists()) { open(OfficeActivity::class.java, "path" to File(dir, "sample.docx").path); rest(600); shot("viewers-8-word"); check("word: text is shown", ui { sees("Word test heading") }, texts()) }
    }

    /** The photo editor: crop, sliders, filters, drawing, text and saving. */
    private fun photo() {
        val src = File(dir, "photo 1.jpg"); val out = File(dir, "photo 1_edited.jpg"); out.delete()
        open(PhotoEditorActivity::class.java, "path" to src.path); until("editor shows the size") { sees("1600×1067") }; shot("photo-1-start")
        fun ed() = all().filterIsInstance<EditorView>().first()
        /** The point of the screen where a place in the picture (0 to 1) is shown. */
        fun at(fx: Float, fy: Float): Pair<Float, Float> = ui { val v = ed(); val b = v.image()!!; val s = minOf(v.width.toFloat() / b.width, v.height.toFloat() / b.height); val p = IntArray(2); v.getLocationInWindow(p)
            (p[0] + (v.width - b.width * s) / 2 + fx * b.width * s) to (p[1] + (v.height - b.height * s) / 2 + fy * b.height * s) }
        tap("Crop"); drag(listOf(at(0.99f, 0.99f), at(0.5f, 0.5f)), 300); rest(200); shot("photo-2-crop")
        val c = ui { android.graphics.RectF(ed().crop) }; check("crop: a corner follows the finger", c.right in 700f..900f && c.bottom in 450f..620f && c.left == 0f, c)
        tap("Apply", 0, 700); val size = ui { ed().bmp!!.let { it.width to it.height } }; check("crop: the picture is smaller", size.first in 700..900 && size.second in 450..620, size)
        turn(true); shot("photo-6-sideways"); turn(false)
        tap("Undo", 0, 500); check("undo brings it back", ui { ed().bmp!!.width } == 1600)
        tap("Adjust"); shot("photo-3-adjust"); val (sx, sy) = ui { spot(find("Contrast", 1) ?: all().filterIsInstance<android.widget.SeekBar>()[1]) }
        tapAt(sx + 200, sy); rest(300); val adj = ui { ed().adj.toList() }; check("adjust: the slider changes the contrast", adj[1] > 20 && adj[0] == 0, adj); tap("Apply", 0, 700)
        tap("Filters"); tap("Sepia"); shot("photo-4-filter"); check("filter: is previewed", ui { ed().filterIdx == 2 && ed().previewFilter != null }); tap("Cancel")
        tap("Draw"); drag(listOf(at(0.2f, 0.2f), at(0.5f, 0.35f), at(0.8f, 0.2f)), 500); shot("photo-5-draw")
        val red = ui { ed().work!!.getPixel(800, (1067 * 0.35f).toInt()) }; check("draw: the line follows the finger", Color.red(red) > 200 && Color.green(red) < 90, Integer.toHexString(red)); tap("Done", 0, 700)
        tap("Save"); tap("Save as a new copy", 0, 1500); until("the edited copy is saved") { out.exists() && out.length() > 10_000 }
        val o = BitmapFactory.decodeFile(out.path); check("the copy has the drawing", o != null && Color.red(o.getPixel(800, 373)) > 180 && Color.green(o.getPixel(800, 373)) < 110); check("the original is unchanged", BitmapFactory.decodeFile(src.path).getPixel(800, 373).let { Color.green(it) > 110 }); out.delete()
    }

    /** The player and the video editor: drag the end of the kept part, save it, and measure the result. */
    private fun video() {
        val clip = File(dir, "clip.mp4"); val out = File(dir, "clip_trim.mp4"); out.delete(); val full = length(clip); check("sample video is six seconds long", full in 5500..6500, full)
        open(PlayerActivity::class.java, "paths" to arrayListOf(clip.path), "index" to 0); rest(1500); shot("video-1-player")
        open(VideoEditorActivity::class.java, "path" to clip.path)
        fun bar() = all().filterIsInstance<TrimBar>().first()
        until("video is ready", 8000) { bar().end > 5000 }; rest(500); shot("video-2-editor")
        val (l, w, y) = ui { val p = IntArray(2); bar().getLocationInWindow(p); Triple(p[0].toFloat(), bar().width.toFloat(), p[1] + bar().height / 2f) }; val pad = 14 * d
        drag(listOf(l + w - pad to y, l + w / 2 to y), 400); rest(500); val e = ui { bar().end }; check("the end marker follows the finger", e in 2600..3400, e)
        drag(listOf(l + pad to y, l + pad + (w - 2 * pad) / 6 to y), 400); rest(500); val s = ui { bar().start }; check("the start marker follows the finger", s in 700..1300, s); shot("video-3-range")
        tap("Save trimmed", 0, 2500); until("the trimmed video is saved", 9000) { out.exists() && sees("Saved") }; val got = length(out); check("it has the chosen length", got in 1500..3300, got); shot("video-4-saved"); closeDialog(); out.delete()
    }
}

/** Sample files that the tests make themselves. */
object Samples {
    /** Three small PowerPoint slides. */
    fun slides(f: File) = ZipOutputStream(f.outputStream()).use { z ->
        fun put(n: String, t: String) { z.putNextEntry(ZipEntry(n)); z.write(("<?xml version=\"1.0\" encoding=\"UTF-8\"?>$t").toByteArray()); z.closeEntry() }
        val a = "http://schemas.openxmlformats.org/drawingml/2006/main"; val p = "http://schemas.openxmlformats.org/presentationml/2006/main"
        val r = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"; val pr = "http://schemas.openxmlformats.org/package/2006/relationships"
        put("ppt/presentation.xml", "<p:presentation xmlns:p=\"$p\" xmlns:r=\"$r\"><p:sldIdLst>" + (1..3).joinToString("") { "<p:sldId id=\"${255 + it}\" r:id=\"rId$it\"/>" } + "</p:sldIdLst></p:presentation>")
        put("ppt/_rels/presentation.xml.rels", "<Relationships xmlns=\"$pr\">" + (1..3).joinToString("") { "<Relationship Id=\"rId$it\" Type=\"$r/slide\" Target=\"slides/slide$it.xml\"/>" } + "</Relationships>")
        for (i in 1..3) put("ppt/slides/slide$i.xml", "<p:sld xmlns:p=\"$p\" xmlns:a=\"$a\"><p:cSld><p:spTree><p:sp><p:txBody><a:p><a:r><a:rPr sz=\"2800\"/><a:t>Slide number $i</a:t></a:r></a:p><a:p><a:r><a:t>Some text on it</a:t></a:r></a:p></p:txBody></p:sp></p:spTree></p:cSld></p:sld>")
    }

    /** Six seconds of silent video, drawn frame by frame. */
    fun film(f: File) {
        val fmt = MediaFormat.createVideoFormat("video/avc", 640, 360).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface); setInteger(MediaFormat.KEY_BIT_RATE, 1_000_000); setInteger(MediaFormat.KEY_FRAME_RATE, 15); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1) }
        val enc = MediaCodec.createEncoderByType("video/avc"); enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        val s = enc.createInputSurface(); enc.start()
        val mux = MediaMuxer(f.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); var track = -1; val info = MediaCodec.BufferInfo(); var n = 0L
        fun drain(end: Boolean) {
            while (true) {
                val i = enc.dequeueOutputBuffer(info, if (end) 20_000 else 0)
                if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!end) return else continue }
                if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = mux.addTrack(enc.outputFormat); mux.start(); continue }
                if (i < 0) continue
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && info.size > 0) { info.presentationTimeUs = n++ * 1_000_000 / 15; mux.writeSampleData(track, enc.getOutputBuffer(i)!!, info) }
                enc.releaseOutputBuffer(i, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }
        val p = Paint(1).apply { textSize = 120f }
        for (i in 0 until 90) { val c = s.lockHardwareCanvas(); c.drawColor(Color.HSVToColor(floatArrayOf(190f + i / 3f, 0.6f, 0.8f))); p.color = Color.WHITE; c.drawText("${i / 15}", 280f, 220f, p); c.drawCircle(40f + i * 6, 310f, 20f, p); s.unlockCanvasAndPost(c); drain(false); SystemClock.sleep(8) }
        enc.signalEndOfInputStream(); drain(true); enc.stop(); enc.release(); mux.stop(); mux.release()
    }
}
