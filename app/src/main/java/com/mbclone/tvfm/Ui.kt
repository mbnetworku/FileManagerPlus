package com.mbclone.tvfm

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

/** Reads a colour in a way that also works on Android 5, where Context.getColor does not exist. */
fun Context.tint(id: Int): Int = ContextCompat.getColor(this, id)

/** Reads a colour that changes with the view's state (it turns white while the row or button has the cursor). */
fun Context.tints(id: Int): android.content.res.ColorStateList = ContextCompat.getColorStateList(this, id)!!

/** One line in a simple list screen (Trash, Duplicates, Settings, Network). */
data class Row(
    val title: String,
    val sub: String = "",
    val meta: String = "",
    val icon: Drawable? = null,
    val header: Boolean = false,     // a section title: not selectable
    val checked: Boolean = false,    // shows a tick mark when true
    val tag: Any? = null,
    val tintIcon: Boolean = false    // true for one-colour icons that should follow the theme
)

/** One choice in a menu, or one button in the details panel. */
class Act(val label: String, val icon: Int, val danger: Boolean = false, val primary: Boolean = false, val run: () -> Unit)

/** Shared building blocks so every screen looks and behaves the same. */
object Ui {
    /** A number that stands for one text, so a list can recognise the same row again after it is refreshed. */
    fun idOf(s: String): Long { var h = -3750763034362895579L; for (c in s) h = (h xor c.code.toLong()) * 1099511628211L; return h }

    /** Converts dp to pixels. */
    fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    /** True on phones and tablets, which get a touch layout instead of the TV one. See [Device]. */
    fun compact(ctx: Context) = !Device.isTv(ctx)

    /** A text button for tool rows. */
    fun button(ctx: Context, text: String, onClick: () -> Unit): TextView = TextView(ctx).apply {
        this.text = text; minHeight = dp(ctx, if (compact(ctx)) 44 else 36); textSize = 13f
        setTextColor(ctx.tints(R.color.on_row)); gravity = Gravity.CENTER; maxLines = 1
        setPadding(dp(ctx, 14), dp(ctx, 6), dp(ctx, 14), dp(ctx, 6))
        background = ContextCompat.getDrawable(ctx, R.drawable.bg_button)
        isFocusable = true; isClickable = true
        setOnClickListener { onClick() }; Glass.lift(this, 1.05f)
        layoutParams = LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(ctx, 6) }
    }

    /** A button with an icon and a label side by side; used by the toolbar, menus and the details panel. */
    fun iconButton(ctx: Context, a: Act, bg: Int, height: Int, textSp: Float = 12.5f): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(ctx, 10), 0, dp(ctx, 10), 0)
        background = ContextCompat.getDrawable(ctx, bg)
        isFocusable = true; isClickable = true; contentDescription = a.label
        minimumHeight = dp(ctx, height)
        addView(ImageView(ctx).apply {
            isDuplicateParentStateEnabled = true                      // follows the button's focus colour
            setImageResource(a.icon)
            imageTintList = ctx.tints(if (a.danger) R.color.on_row_danger else R.color.on_row_accent)
        }, LinearLayout.LayoutParams(dp(ctx, 17), dp(ctx, 17)).apply { rightMargin = dp(ctx, 8) })
        addView(TextView(ctx).apply {
            isDuplicateParentStateEnabled = true
            text = a.label; textSize = textSp; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
            setTextColor(ctx.tints(if (a.danger) R.color.on_row_danger else R.color.on_row))
        }, LinearLayout.LayoutParams(-2, -2))
        setOnClickListener { a.run() }; Glass.lift(this, 1.04f)
    }

    /** Page skeleton: a title, a hint line, a row of buttons, then a list that fills the rest. */
    class Screen(val root: LinearLayout, val title: TextView, val hint: TextView, val bar: LinearLayout, val list: RowList, val body: LinearLayout)

    /** True when no item is highlighted. While a mouse or finger is used, Android parks the focus on a whole list, so that counts too. */
    fun cursorLost(root: View): Boolean = root.findFocus().let { it == null || it is RecyclerView }

    /** Builds the page skeleton used by every screen except the main browser and the viewers. */
    fun screen(ctx: Context, titleText: String): Screen {
        val small = compact(ctx)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = Glass.backdrop(ctx)
            setPadding(dp(ctx, if (small) 10 else 24), dp(ctx, 14), dp(ctx, if (small) 10 else 24), dp(ctx, 12))
        }
        val title = TextView(ctx).apply {
            text = titleText; textSize = 21f; typeface = Typeface.DEFAULT_BOLD; maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE
            setTextColor(ctx.tint(R.color.text))
        }
        val hint = TextView(ctx).apply { textSize = 12f; maxLines = 2; ellipsize = TextUtils.TruncateAt.END; setTextColor(ctx.tint(R.color.text_dim)) }
        val bar = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        // Many buttons: let the row scroll sideways when they do not fit.
        val barScroll = HorizontalScrollView(ctx).apply { isFocusable = false; isHorizontalScrollBarEnabled = false; addView(bar) }
        val names = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; addView(title); addView(hint) }
        if (small) {
            root.addView(names)
            root.addView(barScroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(ctx, 8) })
        } else {
            // TV: title on the left and buttons on the right, so the list keeps the height.
            root.addView(LinearLayout(ctx).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(names, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(ctx, 16) })
                addView(barScroll, LinearLayout.LayoutParams(-2, -2))
            })
        }
        val list = RowList(ctx)
        val body = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        body.addView(LinearLayout(ctx).apply {
            background = Glass.panel(ctx, 22)
            setPadding(dp(ctx, 6), dp(ctx, 6), dp(ctx, 6), dp(ctx, 6))
            addView(list, LinearLayout.LayoutParams(-1, -1))
        }, LinearLayout.LayoutParams(0, -1, 1f))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = dp(ctx, 10) })
        return Screen(root, title, hint, bar, list, body)
    }

    /** Opens a menu of [acts] with icons, below [head] if there is one. Long menus use two columns so they need little or no scrolling. */
    fun menu(act: Activity, title: String, acts: List<Act>, head: View? = null): AlertDialog {
        val twoColumns = acts.size > 6
        val high = if (compact(act)) 46 else 40                       // fingers need a little more room than a cursor
        val box = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(act, 12), dp(act, 6), dp(act, 12), dp(act, 12)) }
        head?.let { box.addView(it) }
        lateinit var dlg: AlertDialog
        val rows = acts.map { a -> iconButton(act, Act(a.label, a.icon, a.danger) { dlg.dismiss(); a.run() }, R.drawable.bg_menu_row, high, if (compact(act) && twoColumns) 13f else 14f) }
        val step = if (twoColumns) 2 else 1
        for (i in rows.indices step step) {
            val line = LinearLayout(act)
            for (j in 0 until step) line.addView(rows.getOrNull(i + j) ?: View(act), LinearLayout.LayoutParams(0, dp(act, high), 1f).apply { setMargins(dp(act, 2), dp(act, 1), dp(act, 2), dp(act, 1)) })
            box.addView(line)
        }
        dlg = AlertDialog.Builder(act, R.style.DialogTheme).setTitle(title).setView(ScrollView(act).apply { isFocusable = false; addView(box) }).create()
        dlg.show(); Glass.frost(dlg)
        sizeMenu(dlg.window, act, if (twoColumns) 460 else 340)
        rows.firstOrNull()?.let { it.requestFocus(); it.post { it.requestFocus() } }   // some TVs move focus once after layout
        return dlg
    }

    /** Keeps a menu window compact on a TV and nearly full width on a phone. */
    fun sizeMenu(window: android.view.Window?, ctx: Context, widthDp: Int) {
        val screen = ctx.resources.displayMetrics.widthPixels
        window?.setLayout(minOf(dp(ctx, widthDp), (screen * 0.92f).toInt()), WindowManager.LayoutParams.WRAP_CONTENT)
    }
}

/**
 * A vertical list of [Row]s made for a TV remote: the row with the cursor is filled with colour, and the cursor
 * stays on the same row when the list is refreshed.
 */
class RowList(ctx: Context) : RecyclerView(ctx) {
    var onClick: ((Int) -> Unit)? = null
    var onLong: ((Int) -> Unit)? = null
    var onMove: ((Int) -> Unit)? = null        // the cursor moved to this row
    var onRight: (() -> Boolean)? = null       // RIGHT was pressed on a row
    private var held: View? = null
    var cursor = 0
        private set
    var rows: List<Row> = emptyList()
        set(v) { field = v; cursor = cursor.coerceIn(0, (v.size - 1).coerceAtLeast(0)); adapter?.notifyDataSetChanged() }

    private class VH(val row: LinearLayout, val icon: ImageView, val title: TextView, val sub: TextView, val meta: TextView) : ViewHolder(row)

    init {
        layoutManager = LinearLayoutManager(ctx); itemAnimator = null; clipToPadding = false
        adapter = object : Adapter<VH>() {
            init { setHasStableIds(true) }                         // keeps the cursor in place when the rows are refreshed
            override fun getItemId(p: Int) = p.toLong()
            override fun getItemCount() = rows.size
            override fun onCreateViewHolder(parent: ViewGroup, type: Int) = makeRow()
            override fun onBindViewHolder(h: VH, p: Int) = bind(h, rows[p])
        }
    }

    /** After a mouse click nothing is highlighted; the next remote key then starts from the row that was used last. */
    private val touchEnded = android.view.ViewTreeObserver.OnTouchModeChangeListener { touch -> if (!touch && Ui.cursorLost(rootView)) post { focusAt(cursor) } }
    override fun onAttachedToWindow() { super.onAttachedToWindow(); viewTreeObserver.addOnTouchModeChangeListener(touchEnded) }
    override fun onDetachedFromWindow() { viewTreeObserver.removeOnTouchModeChangeListener(touchEnded); super.onDetachedFromWindow() }

    /** Creates an empty row; its texts and icon copy the row's focus state so they turn white together. */
    private fun makeRow(): VH {
        val c = context
        fun label(size: Float, color: Int) = TextView(c).apply {
            isDuplicateParentStateEnabled = true; textSize = size; setTextColor(c.tints(color)); maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        val icon = ImageView(c).apply { isDuplicateParentStateEnabled = true }
        val title = label(14f, R.color.on_row); val sub = label(11f, R.color.on_row_dim)
        val meta = label(11f, R.color.on_row_dim).apply { gravity = Gravity.END; maxLines = 2 }
        val col = LinearLayout(c).apply { isDuplicateParentStateEnabled = true; orientation = LinearLayout.VERTICAL; addView(title); addView(sub) }
        val row = LinearLayout(c).apply {
            gravity = Gravity.CENTER_VERTICAL; background = ContextCompat.getDrawable(c, R.drawable.bg_card); Glass.lift(this, 1.01f)
            layoutParams = LayoutParams(-1, -2).apply { setMargins(0, Ui.dp(c, 1), 0, Ui.dp(c, 1)) }
            addView(icon, LinearLayout.LayoutParams(Ui.dp(c, 30), Ui.dp(c, 30)).apply { rightMargin = Ui.dp(c, 12) })
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            addView(meta, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = Ui.dp(c, 12) })
        }
        return VH(row, icon, title, sub, meta)
    }

    /** Fills a row. Section titles are shown smaller and cannot take the cursor. */
    private fun bind(h: VH, r: Row) {
        val c = context
        h.row.isFocusable = !r.header; h.row.isClickable = !r.header
        h.row.setPadding(Ui.dp(c, 12), Ui.dp(c, if (r.header) 12 else 7), Ui.dp(c, 14), Ui.dp(c, if (r.header) 4 else 7))
        h.title.text = (if (r.checked) "✓  " else "") + r.title
        h.title.textSize = if (r.header) 11.5f else 14f
        h.title.setTextColor(c.tints(if (r.header || r.checked) R.color.on_row_accent else R.color.on_row))
        h.sub.text = r.sub; h.sub.visibility = if (r.sub.isEmpty()) View.GONE else View.VISIBLE
        h.meta.text = r.meta; h.meta.visibility = if (r.meta.isEmpty()) View.GONE else View.VISIBLE
        h.icon.visibility = if (r.icon == null) View.GONE else View.VISIBLE
        h.icon.setImageDrawable(r.icon)
        h.icon.imageTintList = if (r.tintIcon) c.tints(R.color.on_row_accent) else null
        h.row.isSelected = r.checked
        h.row.setOnClickListener { val p = h.adapterPosition; if (p in rows.indices && !rows[p].header) { cursor = p; onClick?.invoke(p) } }
        h.row.setOnLongClickListener { val p = h.adapterPosition; if (p in rows.indices && onLong != null) { cursor = p; onLong?.invoke(p); true } else false }
        h.row.setOnFocusChangeListener { v, has ->
            // Leave a soft mark on the row the cursor came from, so it is clear which item the side buttons act on.
            if (has) { held?.isActivated = false; held = null } else if (onRight != null) { held = v; v.isActivated = true }
            if (has && h.adapterPosition >= 0) { cursor = h.adapterPosition; onMove?.invoke(cursor) }
        }
        h.row.setOnKeyListener { _, code, ev ->
            ev.action == KeyEvent.ACTION_DOWN && when (code) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> onRight?.invoke() == true
                KeyEvent.KEYCODE_DPAD_DOWN -> h.adapterPosition == rows.lastIndex          // stop at the end instead of leaving the list
                else -> false
            }
        }
        h.row.isActivated = false
    }

    /** Moves the cursor to a row (or the next selectable one), waiting until that row exists on screen. */
    fun focusAt(pos: Int, tries: Int = 12) {
        val p = (pos.coerceAtLeast(0) until rows.size).firstOrNull { !rows[it].header } ?: rows.indexOfLast { !it.header }
        if (p < 0) return
        cursor = p
        val v = findViewHolderForAdapterPosition(p)?.itemView
        if (v != null) { v.requestFocus(); return }
        scrollToPosition(p)
        if (tries > 0) postDelayed({ focusAt(p, tries - 1) }, 50)
    }
}

/**
 * The panel on the right of the TV layout. It shows a preview and facts about the item under the cursor, and holds
 * its actions as buttons, so nobody has to know about holding OK. RIGHT enters it, LEFT goes back to the list.
 */
class DetailsPane(private val ctx: Context, private val onLeave: () -> Unit) : LinearLayout(ctx) {
    private val well = android.widget.FrameLayout(ctx)
    val image = ImageView(ctx)
    private val title = TextView(ctx)
    private val facts = TextView(ctx)
    private val buttons = LinearLayout(ctx)
    private var signature = ""

    init {
        orientation = VERTICAL
        background = Glass.panel(ctx, 22)
        val p = Ui.dp(ctx, 12); setPadding(p, p, p, p)
        well.background = ContextCompat.getDrawable(ctx, R.drawable.panel_well)
        well.clipToOutline = true
        well.addView(image, android.widget.FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
        addView(well, LayoutParams(-1, Ui.dp(ctx, 112)))
        title.apply { textSize = 15f; typeface = Typeface.DEFAULT_BOLD; maxLines = 2; ellipsize = TextUtils.TruncateAt.MIDDLE; setTextColor(ctx.tint(R.color.text)) }
        facts.apply { textSize = 11.5f; setLineSpacing(Ui.dp(ctx, 2).toFloat(), 1f); maxLines = 7; ellipsize = TextUtils.TruncateAt.END; setTextColor(ctx.tint(R.color.text_dim)) }
        addView(title, LayoutParams(-1, -2).apply { topMargin = Ui.dp(ctx, 10) })
        addView(facts, LayoutParams(-1, -2).apply { topMargin = Ui.dp(ctx, 4) })
        addView(View(ctx), LayoutParams(-1, 0, 1f))
        buttons.orientation = VERTICAL
        addView(buttons, LayoutParams(-1, -2).apply { topMargin = Ui.dp(ctx, 8) })
    }

    /** Shows an icon with space around it. A null [tintColor] keeps the drawable's own colours. */
    fun icon(d: Drawable?, tintColor: Int? = null) {
        image.scaleType = ImageView.ScaleType.FIT_CENTER
        val v = Ui.dp(ctx, 26); image.setPadding(v, v, v, v)
        image.imageTintList = tintColor?.let { android.content.res.ColorStateList.valueOf(it) }
        image.setImageDrawable(d)
    }

    /** Shows a real picture (photo or video frame) filling the preview area. */
    fun picture(b: Bitmap) {
        image.scaleType = ImageView.ScaleType.CENTER_CROP; image.setPadding(0, 0, 0, 0); image.imageTintList = null
        image.setImageBitmap(b)
    }

    /** Sets the name and the lines of facts under it. */
    fun text(name: String, lines: List<String>) { title.text = name; facts.text = lines.filter { it.isNotBlank() }.joinToString("\n") }

    /**
     * Shows the action buttons, two per line; a primary action gets a line of its own.
     * The buttons are only rebuilt when their labels change, so moving through a list stays smooth.
     */
    fun actions(list: List<Act>) {
        current = list
        val sig = list.joinToString("|") { it.label + it.primary }
        if (sig == signature) return
        signature = sig
        val at = all().indexOfFirst { it.isFocused }
        buttons.removeAllViews()
        var line: LinearLayout? = null
        list.forEachIndexed { i, a ->
            // Look the action up again when pressed: by then the cursor may be on another file with the same buttons.
            val b = Ui.iconButton(ctx, Act(a.label, a.icon, a.danger) { current.getOrNull(i)?.run?.invoke() }, if (a.primary) R.drawable.bg_primary else R.drawable.bg_button, 34, 12f)
            b.setOnKeyListener { v, code, ev -> ev.action == KeyEvent.ACTION_DOWN && step(v, code) }
            val lp = LayoutParams(0, Ui.dp(ctx, 34), 1f)
            if (a.primary) {
                line = null
                buttons.addView(LinearLayout(ctx).apply { addView(b, lp) }, LayoutParams(-1, -2).apply { bottomMargin = Ui.dp(ctx, 5) })
            } else {
                val l = line ?: LinearLayout(ctx).also { buttons.addView(it, LayoutParams(-1, -2).apply { bottomMargin = Ui.dp(ctx, 5) }) }
                if (l.childCount > 0) lp.leftMargin = Ui.dp(ctx, 5)
                l.addView(b, lp)
                line = if (l.childCount < 2) l else null
            }
        }
        line?.addView(View(ctx), LayoutParams(0, 1, 1f).apply { leftMargin = Ui.dp(ctx, 5) })      // keep a single last button at half width
        if (at >= 0) all().let { it.getOrNull(at.coerceAtMost(it.lastIndex))?.requestFocus() }      // stay on the same button
    }

    /** Moves the cursor between the buttons. Android's own choice goes from a wide button to the right column below it. */
    private fun step(v: View, code: Int): Boolean {
        val line = v.parent as? ViewGroup ?: return false
        val row = buttons.indexOfChild(line); val col = line.indexOfChild(v)
        /** Goes to the same column of another line, or to its first button. */
        fun to(r: Int): Boolean {
            val l = buttons.getChildAt(r) as? ViewGroup ?: return false
            return (l.getChildAt(col)?.takeIf { it.isFocusable } ?: l.getChildAt(0)).requestFocus()
        }
        return when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> if (col == 0) { onLeave(); true } else false
            KeyEvent.KEYCODE_DPAD_RIGHT -> line.getChildAt(col + 1)?.isFocusable != true      // nothing further right
            KeyEvent.KEYCODE_DPAD_DOWN -> { to(row + 1); true }
            KeyEvent.KEYCODE_DPAD_UP -> row > 0 && to(row - 1)                                // the first line goes up to the toolbar
            else -> false
        }
    }

    /** Every button in reading order. */
    private fun all(): List<View> = (0 until buttons.childCount).flatMap { i -> (buttons.getChildAt(i) as ViewGroup).let { l -> (0 until l.childCount).map { l.getChildAt(it) } } }.filter { it.isFocusable }
    private var current: List<Act> = emptyList()

    /** Puts the cursor on the first action. Returns false if there is none. */
    fun enter(): Boolean = (buttons.getChildAt(0) as? ViewGroup)?.getChildAt(0)?.requestFocus() == true
}

/**
 * Asks for one line of text. The keyboard opens by itself, and [initial] is marked so that typing replaces it;
 * with [baseOnly] the file ending (".txt") is not marked and stays.
 */
fun askText(act: Activity, title: String, initial: String, okLabel: String, hint: String = "", baseOnly: Boolean = false, number: Boolean = false, done: (String) -> Unit) {
    val et = android.widget.EditText(act).apply {
        setText(initial); setSingleLine(true); textSize = 16f; this.hint = hint
        setTextColor(act.tint(R.color.text)); setHintTextColor(act.tint(R.color.text_dim))
        background = ContextCompat.getDrawable(act, R.drawable.panel_well)
        setPadding(Ui.dp(act, 14), Ui.dp(act, 10), Ui.dp(act, 14), Ui.dp(act, 10))
        if (number) inputType = android.text.InputType.TYPE_CLASS_NUMBER
        imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
    }
    val box = android.widget.FrameLayout(act).apply { setPadding(Ui.dp(act, 20), Ui.dp(act, 12), Ui.dp(act, 20), Ui.dp(act, 4)); addView(et) }
    val dlg = AlertDialog.Builder(act, R.style.DialogTheme).setTitle(title).setView(box)
        .setNegativeButton("Cancel", null).setPositiveButton(okLabel) { _, _ -> done(et.text.toString()) }.create()
    dlg.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
    dlg.show(); Glass.frost(dlg)
    et.setOnEditorActionListener { _, _, _ -> dlg.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); true }
    val end = if (baseOnly && initial.lastIndexOf('.') > 0) initial.lastIndexOf('.') else initial.length
    et.requestFocus(); et.setSelection(0, end)
    et.postDelayed({ (act.getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).showSoftInput(et, 0) }, 150)
    // TV keyboards move the cursor to the end while they open, so mark the old text again if nothing was typed yet.
    for (t in longArrayOf(500, 900, 1400, 2000)) et.postDelayed({
        if (end > 0 && et.text.toString() == initial && et.selectionStart == initial.length && et.selectionEnd == initial.length) et.setSelection(0, end)
    }, t)
}

/** A progress window with a Cancel button, shared by app extraction and similar jobs. */
class Busy(private val act: Activity, title: String, onCancel: () -> Unit) {
    private val line = TextView(act).apply { textSize = 14f; maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE; setTextColor(act.tint(R.color.text)) }
    private val bar = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply {
        max = 1000; isIndeterminate = true; progressDrawable = ContextCompat.getDrawable(act, R.drawable.bar_usage)
    }
    private val stat = TextView(act).apply { textSize = 12f; setTextColor(act.tint(R.color.text_dim)) }
    private var last = 0L
    private val dlg: AlertDialog

    init {
        val box = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(act, 24), Ui.dp(act, 12), Ui.dp(act, 24), Ui.dp(act, 4))
            addView(line); addView(bar, LinearLayout.LayoutParams(-1, Ui.dp(act, 8)).apply { topMargin = Ui.dp(act, 10); bottomMargin = Ui.dp(act, 8) }); addView(stat)
        }
        dlg = AlertDialog.Builder(act, R.style.DialogTheme).setTitle(title).setView(box).setCancelable(false).setNegativeButton("Cancel", null).create()
        dlg.show(); Glass.frost(dlg)
        dlg.getButton(AlertDialog.BUTTON_NEGATIVE).apply {
            requestFocus()
            setOnClickListener { onCancel(); text = "Cancelling…"; isEnabled = false }
        }
    }

    /** Changes the main line of text. */
    fun say(text: String) = act.runOnUiThread { line.text = text }

    /** Updates the bar; safe to call very often from a worker thread. */
    fun progress(done: Long, total: Long) {
        val now = SystemClock.elapsedRealtime()
        if (now - last < 120 && done < total) return
        last = now
        act.runOnUiThread {
            bar.isIndeterminate = false
            bar.progress = (done * 1000 / total.coerceAtLeast(1)).toInt()
            stat.text = "${Util.size(done)} of ${Util.size(total)}"
        }
    }

    /** Closes the window. */
    fun close() { if (!act.isDestroyed) dlg.dismiss() }
}

/** A toolbar button with an icon above a short label, used by the phone layout's selection bar. */
class RailButton(ctx: Context, icon: Int, label: String) : LinearLayout(ctx) {
    init {
        orientation = VERTICAL; gravity = Gravity.CENTER
        val d = Ui.dp(ctx, 4); setPadding(d, d, d, d)
        background = ContextCompat.getDrawable(ctx, R.drawable.bg_button)
        isFocusable = true; isClickable = true
        addView(ImageView(ctx).apply {
            isDuplicateParentStateEnabled = true; setImageResource(icon)
            imageTintList = ctx.tints(if (icon == R.drawable.ic_delete) R.color.on_row_danger else R.color.on_row_accent)
        }, LayoutParams(Ui.dp(ctx, 22), Ui.dp(ctx, 22)))
        addView(TextView(ctx).apply {
            isDuplicateParentStateEnabled = true; text = label; textSize = 10.5f; maxLines = 1; gravity = Gravity.CENTER; setTextColor(ctx.tints(R.color.on_row))
        }, LayoutParams(-2, -2))
        layoutParams = LayoutParams(Ui.dp(ctx, 64), -2).apply { rightMargin = Ui.dp(ctx, 6) }
    }
}

/**
 * Plain dialog lists do not show which line the remote is on. This swaps such a list for a column of real
 * focusable rows that look like every other menu, and keeps the original click behaviour.
 */
private fun tvSelector(list: ListView?): Boolean {
    list ?: return false
    val ctx = list.context
    val parent = list.parent as? ViewGroup ?: return false
    val ad = list.adapter ?: return false
    val box = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(Ui.dp(ctx, 14), Ui.dp(ctx, 4), Ui.dp(ctx, 14), Ui.dp(ctx, 10)) }
    fun ticked(i: Int) = try { list.isItemChecked(i) } catch (_: Throwable) { false }
    val rows = (0 until ad.count).map { i ->
        val src = ad.getView(i, null, list)
        val label = (src.findViewById<TextView>(android.R.id.text1)?.text ?: (src as? TextView)?.text ?: "").toString()
        TextView(ctx).apply {
            text = (if (ticked(i)) "✓   " else "") + label
            textSize = 14f; setTextColor(ctx.tints(if (ticked(i)) R.color.on_row_accent else R.color.on_row))
            maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE; gravity = Gravity.CENTER_VERTICAL
            setPadding(Ui.dp(ctx, 12), 0, Ui.dp(ctx, 12), 0)
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_menu_row)
            isFocusable = true; isClickable = true
            setOnClickListener { list.performItemClick(this, i, ad.getItemId(i)) }
            box.addView(this, LinearLayout.LayoutParams(-1, Ui.dp(ctx, 40)).apply { setMargins(0, Ui.dp(ctx, 1), 0, Ui.dp(ctx, 1)) })
        }
    }
    val at = parent.indexOfChild(list)
    val lp = list.layoutParams
    parent.removeView(list)
    parent.addView(ScrollView(ctx).apply { isFocusable = false; addView(box) }, at, lp)
    // Start on the ticked line of a choice list, otherwise on the first line.
    val first = rows.getOrNull((0 until ad.count).firstOrNull { ticked(it) } ?: 0)
    first?.requestFocus()
    box.post { first?.requestFocus() }
    return true
}

/**
 * Shows a dialog that is ready for a TV remote. Set [careful] for actions that cannot be undone: the cursor then
 * starts on the safe button instead of the one that does the damage.
 */
fun AlertDialog.Builder.showTv(careful: Boolean = false): AlertDialog {
    val d = create(); d.show(); Glass.frost(d)
    d.findViewById<TextView>(android.R.id.message)?.apply { setPadding(paddingLeft, paddingTop, paddingRight, Ui.dp(context, 14)) }     // room above the buttons
    if (tvSelector(d.listView)) Ui.sizeMenu(d.window, d.context, 380)
    else {
        val yes = d.getButton(AlertDialog.BUTTON_POSITIVE); val no = d.getButton(AlertDialog.BUTTON_NEGATIVE)
        val b = if (careful && no?.visibility == View.VISIBLE) no else yes
        b?.post { b.requestFocus() }
    }
    return d
}
