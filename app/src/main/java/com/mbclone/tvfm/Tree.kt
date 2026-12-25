package com.mbclone.tvfm

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.concurrent.Executors

/** One line of the left panel: a section heading, a library/tool entry, or a drive (with its folders on a phone). */
sealed class SideItem
class SHeader(val text: String) : SideItem()
class SLink(val label: String, val icon: Int, val dir: File?, val key: String?, val action: (() -> Unit)?, var sub: String? = null) : SideItem()
class SNode(val file: File, val label: String, val depth: Int, val icon: Int, var expanded: Boolean = false, val sub: String? = null, val used: Int = -1) : SideItem()

/** A named group of entries (LIBRARY, TOOLS...). A null [title] means no heading (the drives at the top). */
class Section(val title: String?, val items: List<SideItem>)

/**
 * The left panel. On a TV it is a flat list: OK opens an entry and RIGHT goes to the files. On a phone the drives
 * can also be unfolded into a folder tree with the small arrow.
 */
class SideAdapter(
    private val ctx: Context,
    private val onOpen: (File) -> Unit,
    private val afterClick: () -> Unit,
    private val showHidden: () -> Boolean,
    private val focusContent: () -> Unit
) : RecyclerView.Adapter<SideAdapter.VH>() {

    var items = ArrayList<SideItem>()
    var current: File? = null
    var currentKey: String? = null
    private var rv: RecyclerView? = null
    private val ui = Handler(Looper.getMainLooper())
    private val bg = Executors.newSingleThreadExecutor()
    private var roots: List<File> = emptyList()
    private val tree = Ui.compact(ctx)
    private fun dp(v: Int) = Ui.dp(ctx, v)

    class VH(val row: LinearLayout, val indent: View, val chev: ImageView, val icon: ImageView, val title: TextView, val sub: TextView, val count: TextView, val bar: ProgressBar) : RecyclerView.ViewHolder(row)

    init { setHasStableIds(true) }

    override fun onAttachedToRecyclerView(r: RecyclerView) { rv = r }

    /** The same drive, folder or tool always gets the same number, so the cursor stays on it when the panel changes. */
    override fun getItemId(p: Int) = when (val i = items[p]) { is SHeader -> Ui.idOf("h:" + i.text); is SLink -> Ui.idOf("l:" + i.label); is SNode -> Ui.idOf("n:" + i.file.path) }

    /** Redraws the entries in place (counts, the mark on the open one) without disturbing the cursor. */
    fun refresh() { notifyItemRangeChanged(0, items.size, Unit) }
    override fun getItemCount() = items.size
    override fun getItemViewType(p: Int) = if (items[p] is SHeader) 0 else 1

    /** Replaces all entries. */
    fun setSections(list: List<Section>, driveRoots: List<File>) {
        roots = driveRoots
        items = ArrayList(list.flatMap { s -> (if (s.title != null) listOf(SHeader(s.title)) else emptyList()) + s.items })
        notifyDataSetChanged()
    }

    /** Creates an empty line; everything in it follows the line's focus colour. */
    override fun onCreateViewHolder(parent: ViewGroup, type: Int): VH {
        fun text(sp: Float, color: Int) = TextView(ctx).apply { isDuplicateParentStateEnabled = true; textSize = sp; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; setTextColor(ctx.tints(color)) }
        val indent = View(ctx)
        val chev = ImageView(ctx).apply { isDuplicateParentStateEnabled = true; imageTintList = ctx.tints(R.color.on_row_dim) }
        val icon = ImageView(ctx).apply { isDuplicateParentStateEnabled = true }
        val title = text(13f, R.color.on_row); val sub = text(10.5f, R.color.on_row_dim); val count = text(11f, R.color.on_row_dim)
        val bar = ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000; progressDrawable = ContextCompat.getDrawable(ctx, R.drawable.bar_usage); isDuplicateParentStateEnabled = true; progressTintList = ctx.tints(R.color.on_row_accent) }
        val col = LinearLayout(ctx).apply {
            isDuplicateParentStateEnabled = true; orientation = LinearLayout.VERTICAL; addView(title); addView(sub)
            addView(bar, LinearLayout.LayoutParams(-1, dp(3)).apply { topMargin = dp(3) })
        }
        val row = LinearLayout(ctx).apply {
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = RecyclerView.LayoutParams(-1, -2).apply { setMargins(0, dp(1), 0, dp(1)) }
            addView(indent, LinearLayout.LayoutParams(0, 1))
            addView(chev, LinearLayout.LayoutParams(dp(20), dp(20)))
            addView(icon, LinearLayout.LayoutParams(dp(17), dp(17)).apply { rightMargin = dp(9) })
            addView(col, LinearLayout.LayoutParams(0, -2, 1f))
            addView(count, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(4) })
        }
        if (type == 0) row.setPadding(dp(10), dp(5), dp(8), dp(1))
        else {
            val v = dp(if (tree) 8 else 4)
            row.background = ContextCompat.getDrawable(ctx, R.drawable.bg_side); row.setPadding(dp(9), v, dp(10), v)
            row.isFocusable = true; row.isClickable = true; Glass.lift(row, 1.03f)
        }
        return VH(row, indent, chev, icon, title, sub, count, bar)
    }

    /** Fills one line. */
    override fun onBindViewHolder(h: VH, pos: Int) {
        val item = items[pos]
        h.chev.visibility = View.GONE; h.sub.visibility = View.GONE; h.bar.visibility = View.GONE; h.count.visibility = View.GONE
        h.icon.visibility = if (item is SHeader) View.GONE else View.VISIBLE
        h.indent.layoutParams.width = 0
        when (item) {
            is SHeader -> { h.title.text = item.text; h.title.textSize = 10.5f; h.title.setTextColor(ctx.tint(R.color.text_dim)) }
            is SLink -> {
                h.title.text = item.label
                h.icon.setImageResource(item.icon); h.icon.imageTintList = ctx.tints(R.color.on_row_accent)
                h.count.text = item.sub ?: ""; h.count.visibility = if (item.sub.isNullOrEmpty()) View.GONE else View.VISIBLE
                h.row.isSelected = (item.key != null && item.key == currentKey) || (item.dir != null && currentKey == null && item.dir == current)
                h.row.setOnClickListener { afterClick(); val d = item.dir; if (d != null) onOpen(d) else item.action?.invoke() }
            }
            is SNode -> {
                h.title.text = item.label
                h.indent.layoutParams.width = dp(12 * item.depth.coerceAtMost(6))
                h.icon.setImageResource(item.icon); h.icon.imageTintList = if (item.depth == 0) ctx.tints(R.color.on_row_accent) else null
                h.sub.text = item.sub ?: ""; h.sub.visibility = if (item.sub.isNullOrEmpty()) View.GONE else View.VISIBLE
                h.bar.visibility = if (item.used >= 0) View.VISIBLE else View.GONE; h.bar.progress = item.used.coerceAtLeast(0)
                h.row.isSelected = currentKey == null && item == openNode()
                if (tree) {
                    h.chev.visibility = View.VISIBLE
                    h.chev.setImageResource(if (item.expanded) R.drawable.ic_expand else R.drawable.ic_chevron)
                    h.chev.setOnClickListener { toggle(item) }                 // the arrow only unfolds; the name opens
                }
                h.row.setOnClickListener { afterClick(); onOpen(item.file) }
            }
        }
        h.row.setOnKeyListener { _, code, ev ->
            when {
                tree || item is SHeader || ev.action != KeyEvent.ACTION_DOWN -> false
                code == KeyEvent.KEYCODE_DPAD_RIGHT -> { focusContent(); true }
                // At either end the cursor stays in the panel instead of slipping into the file list.
                code == KeyEvent.KEYCODE_DPAD_DOWN -> h.adapterPosition == items.lastIndex
                code == KeyEvent.KEYCODE_DPAD_UP -> h.adapterPosition == 0
                else -> false
            }
        }
    }

    /** The deepest visible drive or folder that contains the open folder. */
    private fun openNode(): SNode? {
        val t = current ?: return null
        return items.filterIsInstance<SNode>().filter { t.path == it.file.path || t.path.startsWith(it.file.path + File.separator) }.maxByOrNull { it.file.path.length }
    }

    /** The folders inside [f], by name. */
    private fun listDirs(f: File): List<File> {
        val hidden = showHidden()
        return (f.listFiles { x -> x.isDirectory && (hidden || !x.name.startsWith(".")) } ?: emptyArray()).sortedBy { it.name.lowercase() }
    }

    /** Unfolds or folds one folder. Folders are read in the background so a slow USB drive never freezes the screen. */
    fun toggle(n: SNode) {
        val i = items.indexOf(n); if (i < 0) return
        if (n.expanded) {
            n.expanded = false
            while (i + 1 < items.size && items[i + 1].let { it is SNode && it.depth > n.depth }) items.removeAt(i + 1)
            notifyDataSetChanged()
        } else {
            n.expanded = true
            notifyItemChanged(i)
            bg.execute {
                val kids = listDirs(n.file).map { SNode(it, it.name, n.depth + 1, R.drawable.ic_folder) }
                ui.post {
                    val at = items.indexOf(n)
                    if (at >= 0 && n.expanded) { items.addAll(at + 1, kids); notifyDataSetChanged() }
                }
            }
        }
    }

    /** Marks a library view (Images, Recent...) as the open one, or clears it with null. */
    fun markOpen(k: String?) { currentKey = k; refresh() }

    /** Marks the drive or folder that is open now. */
    fun reveal(target: File) { current = target; refresh() }

    /** Moves the cursor from the file list to the entry that is open now. */
    fun focusCurrent(): Boolean {
        val at = if (currentKey != null) items.indexOfFirst { it is SLink && it.key == currentKey } else items.indexOf(openNode() as SideItem?)
        if (at < 0) return false
        rv?.scrollToPosition(at)
        rv?.post { rv?.findViewHolderForAdapterPosition(at)?.itemView?.requestFocus() }
        return true
    }

    /** Stops the background reader when the screen closes. */
    fun close() { bg.shutdownNow() }
}
