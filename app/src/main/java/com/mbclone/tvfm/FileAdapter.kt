package com.mbclone.tvfm

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.text.TextUtils
import android.text.format.DateUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File

/** One line in the list: a file or folder (plus an optional extra line used by search results). */
data class Entry(val file: File, val isDir: Boolean, val size: Long, val mtime: Long, val sub: String? = null)

/** How one kind of file looks: a glyph on a coloured tile, or a short label such as PDF instead of the glyph. */
class IconStyle(val res: Int, val color: Int, val label: String?)

/** Colours, glyphs and labels for the different kinds of files. */
object FileIcons {
    private val red = 0xFFE5453D.toInt(); private val blue = 0xFF2F7CF0.toInt(); private val green = 0xFF2A9D5C.toInt()
    private val orange = 0xFFE07F14.toInt(); private val gray = 0xFF728095.toInt(); private val brown = 0xFFA2713F.toInt()
    private val pink = 0xFFE0457B.toInt(); private val cyan = 0xFF1687B8.toInt(); private val teal = 0xFF169C96.toInt()
    private val android = 0xFF4F9A3A.toInt()

    /** Picks the look for a file by its extension. Folders use their own drawing. */
    fun of(f: File, isDir: Boolean): IconStyle {
        if (isDir) return IconStyle(R.drawable.ic_folder, 0, null)
        val e = Util.ext(f.name)
        return when (e) {
            "pdf" -> IconStyle(R.drawable.ic_doc, red, "PDF")
            "doc", "docx", "odt", "rtf" -> IconStyle(R.drawable.ic_doc, blue, "DOC")
            "xls", "xlsx", "ods" -> IconStyle(R.drawable.ic_doc, green, "XLS")
            "csv", "tsv" -> IconStyle(R.drawable.ic_doc, green, "CSV")
            "ppt", "pptx", "odp" -> IconStyle(R.drawable.ic_doc, orange, "PPT")
            "txt", "log", "md", "ini", "conf", "cfg", "srt" -> IconStyle(R.drawable.ic_doc, gray, "TXT")
            "json", "xml", "html", "js", "css", "sh", "m3u" -> IconStyle(R.drawable.ic_doc, gray, e.uppercase().take(4))
            "apk", "xapk", "apks", "apkm" -> IconStyle(R.drawable.ic_apps, android, null)
            else -> when (Util.kindOf(f, false)) {
                Kind.IMAGE -> IconStyle(R.drawable.ic_image, teal, null)
                Kind.VIDEO -> IconStyle(R.drawable.ic_movie, cyan, null)
                Kind.AUDIO -> IconStyle(R.drawable.ic_music, pink, null)
                Kind.ARCHIVE -> IconStyle(R.drawable.ic_zip, brown, null)
                else -> IconStyle(R.drawable.ic_doc, gray, e.uppercase().take(4).ifEmpty { null })
            }
        }
    }

    /** The coloured tile behind a glyph: slightly lighter at the top, like light falling on glass. */
    fun tile(color: Int, radiusPx: Float): GradientDrawable {
        fun lighter(c: Int) = c + (255 - c) * 28 / 100
        val top = Color.rgb(lighter(Color.red(color)), lighter(Color.green(color)), lighter(Color.blue(color)))
        return GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, color)).apply { cornerRadius = radiusPx }
    }

    /** A large version of a file's icon for the details panel. */
    fun big(ctx: Context, f: File, isDir: Boolean): Drawable {
        val s = of(f, isDir)
        if (isDir) return ContextCompat.getDrawable(ctx, R.drawable.ic_folder)!!
        val side = Ui.dp(ctx, 60)
        val glyph = ContextCompat.getDrawable(ctx, s.res)!!.mutate().apply { setTint(Color.WHITE) }
        val base = tile(s.color, Ui.dp(ctx, 15).toFloat()).apply { setSize(side, side) }
        return LayerDrawable(arrayOf(base, InsetDrawable(glyph, side / 4)))
    }
}

/**
 * Draws the files as tiles (grid) or rows (list). On a TV the row has a size and a date column, and the item under
 * the remote's cursor becomes a bright raised drop of glass. Pictures, videos and apps show a real preview.
 */
class FileAdapter(
    private val ctx: Context,
    private val onClick: (Entry) -> Unit,
    private val onLong: (Entry) -> Unit,
    private val onFocused: (Int) -> Unit,
    private val toSide: () -> Boolean = { false },
    private val toPane: () -> Boolean = { false },
    private val toTools: () -> Boolean = { false }
) : RecyclerView.Adapter<FileAdapter.VH>() {

    var items: List<Entry> = emptyList()
    var selected: Set<String> = emptySet()
    var grid = true
    private val compact = Ui.compact(ctx)
    private var rv: RecyclerView? = null
    private var held: View? = null                        // the row the cursor came from when it left the list
    private fun dp(v: Int) = Ui.dp(ctx, v)

    class VH(val root: ViewGroup, val icon: ImageView, val label: TextView, val mark: ImageView, val thumb: ImageView,
             val name: TextView, val sub: TextView, val size: TextView, val date: TextView, val check: ImageView, val more: ImageView?) : RecyclerView.ViewHolder(root)

    init { setHasStableIds(true) }
    override fun getItemId(position: Int) = Ui.idOf(items[position].file.path)       // the cursor stays on its file when the list is refreshed
    override fun onAttachedToRecyclerView(r: RecyclerView) { rv = r }
    override fun getItemViewType(position: Int) = if (grid) 1 else 0
    override fun getItemCount() = items.size

    /** A text that turns white (or dark, on the dark theme) together with its row. */
    private fun label(sp: Float, color: Int) = TextView(ctx).apply {
        isDuplicateParentStateEnabled = true; textSize = sp; setTextColor(ctx.tints(color)); maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE
    }

    /** Creates an empty row or tile. The icon box holds the glyph, its label, the folder mark and the preview. */
    override fun onCreateViewHolder(parent: ViewGroup, type: Int): VH {
        val isGrid = type == 1
        val side = if (isGrid) 44 else if (compact) 38 else 28
        val icon = ImageView(ctx).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        val tag = TextView(ctx).apply { gravity = Gravity.CENTER; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; textSize = if (side >= 38) 11f else 8.5f; includeFontPadding = false; maxLines = 1 }
        val mark = ImageView(ctx).apply { setColorFilter(0xB3704000.toInt()) }
        val thumb = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; visibility = View.GONE; clipToOutline = true; outlineProvider = ViewOutlineProvider.BACKGROUND
            background = GradientDrawable().apply { cornerRadius = dp(if (isGrid) 12 else 8).toFloat(); setColor(ctx.tint(R.color.track)) }
        }
        val check = ImageView(ctx).apply { setImageResource(R.drawable.ic_check); setColorFilter(Color.WHITE); setPadding(dp(3), dp(3), dp(3), dp(3)); background = ContextCompat.getDrawable(ctx, R.drawable.bg_checkdot); visibility = View.GONE }
        val name = label(if (isGrid) 12f else 14f, R.color.on_row); val sub = label(10.5f, R.color.on_row_dim)
        val size = label(11.5f, R.color.on_row_dim).apply { gravity = Gravity.END }
        val date = label(11.5f, R.color.on_row_dim).apply { gravity = Gravity.END }

        val box = FrameLayout(ctx)
        box.addView(icon, FrameLayout.LayoutParams(dp(side), dp(side), Gravity.CENTER))
        box.addView(tag, FrameLayout.LayoutParams(dp(side), dp(side), Gravity.CENTER))
        box.addView(mark, FrameLayout.LayoutParams(dp(side * 2 / 5), dp(side * 2 / 5), Gravity.CENTER).apply { topMargin = dp(side / 10) })
        box.addView(thumb, FrameLayout.LayoutParams(if (isGrid) -1 else dp(side), if (isGrid) -1 else dp(side), Gravity.CENTER))

        val root = LinearLayout(ctx).apply { isFocusable = true; isClickable = true }
        var more: ImageView? = null
        if (isGrid) {
            root.orientation = LinearLayout.VERTICAL
            root.setPadding(dp(8), dp(8), dp(8), dp(7)); root.background = ContextCompat.getDrawable(ctx, R.drawable.bg_tile)
            root.layoutParams = RecyclerView.LayoutParams(-1, -2).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) }
            box.addView(check, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.END or Gravity.TOP))
            root.addView(box, LinearLayout.LayoutParams(-1, dp(66)))
            root.addView(name, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) }); root.addView(sub, LinearLayout.LayoutParams(-1, -2))
            Glass.lift(root, 1.05f)
        } else {
            root.gravity = Gravity.CENTER_VERTICAL
            root.setPadding(dp(10), dp(if (compact) 8 else 6), dp(12), dp(if (compact) 8 else 6)); root.background = ContextCompat.getDrawable(ctx, R.drawable.bg_card)
            root.layoutParams = RecyclerView.LayoutParams(-1, -2).apply { setMargins(0, dp(1), 0, dp(1)) }
            root.addView(box, LinearLayout.LayoutParams(dp(side), dp(side)).apply { rightMargin = dp(11) })
            root.addView(LinearLayout(ctx).apply { isDuplicateParentStateEnabled = true; orientation = LinearLayout.VERTICAL; addView(name); addView(sub) }, LinearLayout.LayoutParams(0, -2, 1f))
            root.addView(check, LinearLayout.LayoutParams(dp(20), dp(20)).apply { leftMargin = dp(8) })
            if (!compact) {
                root.addView(size, LinearLayout.LayoutParams(dp(68), -2).apply { leftMargin = dp(8) })
                root.addView(date, LinearLayout.LayoutParams(dp(100), -2).apply { leftMargin = dp(6) })
            }
            else more = ImageView(ctx).apply {
                setImageResource(R.drawable.ic_more); imageTintList = ctx.tints(R.color.on_row_accent); contentDescription = "Actions"
                setPadding(dp(11), dp(11), dp(11), dp(11)); background = ContextCompat.getDrawable(ctx, R.drawable.bg_icon); isFocusable = true; isClickable = true
                root.setPadding(dp(10), dp(5), dp(2), dp(5)); root.addView(this, LinearLayout.LayoutParams(dp(44), dp(44)))
            }
            Glass.lift(root, 1.012f)
        }
        return VH(root, icon, tag, mark, thumb, name, sub, size, date, check, more)
    }

    /** A small mark on the well-known folders, so Downloads or Music can be found at a glance. */
    private fun markFor(name: String): Int? = when (name.lowercase()) {
        "download", "downloads" -> R.drawable.ic_download
        "documents", "document" -> R.drawable.ic_doc
        "movies", "video", "videos" -> R.drawable.ic_play
        "music", "audiobooks", "podcasts", "ringtones", "notifications", "alarms" -> R.drawable.ic_music
        "pictures", "screenshots" -> R.drawable.ic_image
        "dcim", "camera" -> R.drawable.ic_camera
        "android", "extracted apps" -> R.drawable.ic_apps
        else -> null
    }

    /** Fills a row or tile with one file. */
    override fun onBindViewHolder(h: VH, pos: Int) {
        val e = items[pos]
        val style = FileIcons.of(e.file, e.isDir)
        val sizeText = if (e.isDir) "" else Util.size(e.size)
        val dateText = shortDate(e.mtime)
        h.name.text = e.file.name
        h.size.text = sizeText; h.date.text = dateText
        val second = when {
            grid -> if (e.isDir) dateText else sizeText
            compact -> listOf(e.sub ?: "", sizeText, dateText).filter { it.isNotEmpty() }.joinToString("  ·  ")
            else -> e.sub ?: ""
        }
        h.sub.text = second; h.sub.visibility = if (second.isEmpty()) View.GONE else View.VISIBLE
        val ticked = selected.contains(e.file.path)
        h.root.isSelected = ticked; h.root.isActivated = false
        h.check.visibility = if (ticked) View.VISIBLE else View.GONE

        // Icon: a folder drawing, or a coloured tile with a glyph or a short label.
        val mark = if (e.isDir) markFor(e.file.name) else null
        h.mark.visibility = if (mark != null) View.VISIBLE else View.GONE
        if (mark != null) h.mark.setImageResource(mark)
        h.label.text = style.label ?: ""; h.label.visibility = if (style.label != null) View.VISIBLE else View.GONE
        if (e.isDir) { h.icon.background = null; h.icon.setPadding(0, 0, 0, 0); h.icon.clearColorFilter(); h.icon.setImageResource(R.drawable.ic_folder) }
        else {
            val inset = h.icon.layoutParams.width / 5
            h.icon.background = FileIcons.tile(style.color, h.icon.layoutParams.width * 0.26f)
            h.icon.setPadding(inset, inset, inset, inset); h.icon.setColorFilter(Color.WHITE)
            if (style.label != null) h.icon.setImageDrawable(null) else h.icon.setImageResource(style.res)
        }
        h.thumb.visibility = View.GONE; h.thumb.tag = null
        val kind = Util.kindOf(e.file, e.isDir)
        h.thumb.scaleType = if (kind == Kind.APK) ImageView.ScaleType.FIT_CENTER else ImageView.ScaleType.CENTER_CROP
        if (kind == Kind.IMAGE || kind == Kind.VIDEO || (kind == Kind.APK && Util.ext(e.file.name) == "apk")) Thumbs.load(ctx, e.file, kind, h.thumb, dp(120))

        h.root.setOnClickListener { onClick(e) }
        h.root.setOnLongClickListener { onLong(e); true }
        h.more?.setOnClickListener { onLong(e) }
        h.root.setOnKeyListener { _, code, ev -> ev.action == KeyEvent.ACTION_DOWN && leave(code, h.adapterPosition) }
        h.root.setOnFocusChangeListener { v, has ->
            if (has) { held?.isActivated = false; held = null; if (h.adapterPosition >= 0) onFocused(h.adapterPosition) }
            else if (!compact) { held = v; v.isActivated = true }
        }
    }

    /** LEFT from the first column goes to the side panel and RIGHT from the last one to the details panel; DOWN stops at the end. */
    private fun leave(code: Int, pos: Int): Boolean {
        if (compact || pos < 0) return false
        val span = (rv?.layoutManager as? GridLayoutManager)?.spanCount ?: 1
        return when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> pos % span == 0 && toSide()
            KeyEvent.KEYCODE_DPAD_RIGHT -> (pos % span == span - 1 || pos == items.lastIndex) && toPane()
            KeyEvent.KEYCODE_DPAD_UP -> pos < span && toTools()
            KeyEvent.KEYCODE_DPAD_DOWN -> pos / span == items.lastIndex / span            // stay on the last line
            else -> false
        }
    }

    /** "25 Dec, 8:00 AM"; the year is only added for other years. */
    private fun shortDate(t: Long): String =
        DateUtils.formatDateTime(ctx, t, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL)
}
