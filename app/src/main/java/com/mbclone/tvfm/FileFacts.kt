package com.mbclone.tvfm

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import java.io.File

/** Extra facts and a preview for the details panel. Reading them opens the file, so this runs in the background. */
class FileFacts(val lines: List<String>, val picture: Bitmap? = null, val icon: Drawable? = null) {
    companion object {
        val None = FileFacts(emptyList())

        /** Reads what is worth knowing about one file. */
        fun read(ctx: Context, f: File, kind: Kind): FileFacts = when (kind) {
            Kind.FOLDER -> {
                val kids = f.listFiles()
                FileFacts(listOf(when (kids?.size) { null -> "Cannot be read"; 0 -> "Empty"; 1 -> "1 item inside"; else -> "${kids.size} items inside" }))
            }
            Kind.IMAGE -> {
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(f.path, o)
                FileFacts(if (o.outWidth > 0) listOf("${o.outWidth} × ${o.outHeight} pixels") else emptyList(), Thumbs.picture(f, 480))
            }
            Kind.VIDEO, Kind.AUDIO -> media(f, kind)
            Kind.APK -> if (Util.ext(f.name) == "apk") apk(ctx, f) else FileFacts(listOf("App in several parts"))
            else -> None
        }

        /** Length, picture size, artist and a frame or cover from a video or song. */
        private fun media(f: File, kind: Kind): FileFacts {
            val m = MediaMetadataRetriever()
            try {
                m.setDataSource(f.path)
                fun get(k: Int) = m.extractMetadata(k)?.takeIf { it.isNotBlank() }
                val secs = (get(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0) / 1000
                val length = if (secs >= 3600) "%d:%02d:%02d".format(secs / 3600, secs / 60 % 60, secs % 60) else "%d:%02d".format(secs / 60, secs % 60)
                val w = get(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH); val h = get(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                val lines = listOf("Length $length" + if (kind == Kind.VIDEO && w != null) "   ·   $w × $h" else "",
                    listOfNotNull(get(MediaMetadataRetriever.METADATA_KEY_TITLE), get(MediaMetadataRetriever.METADATA_KEY_ARTIST)).joinToString("  ·  "))
                val pic = if (kind == Kind.AUDIO) m.embeddedPicture?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } else m.getFrameAtTime(minOf(secs / 10, 60) * 1_000_000)
                return FileFacts(lines, pic?.let { shrink(it, 480) })
            } finally { try { m.release() } catch (_: Throwable) { } }
        }

        /** Makes a large frame small enough to keep in memory. */
        private fun shrink(b: Bitmap, px: Int): Bitmap = if (b.width <= px) b else Bitmap.createScaledBitmap(b, px, (b.height * px / b.width).coerceAtLeast(1), true)

        /** Name, version and icon of an APK file, and which version is installed now. */
        private fun apk(ctx: Context, f: File): FileFacts {
            val pm = ctx.packageManager
            val p = pm.getPackageArchiveInfo(f.path, 0) ?: return FileFacts(listOf("This APK is damaged or incomplete"))
            val a = p.applicationInfo.apply { sourceDir = f.path; publicSourceDir = f.path }
            val now = try { pm.getPackageInfo(p.packageName, 0).versionName } catch (_: Throwable) { null }
            return FileFacts(listOf("${pm.getApplicationLabel(a)}   ·   version ${p.versionName ?: "?"}", when (now) { null -> "Not installed"; p.versionName -> "This version is installed"; else -> "Installed now: $now" }), icon = pm.getApplicationIcon(a))
        }
    }
}
