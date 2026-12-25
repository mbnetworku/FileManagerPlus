package com.mbclone.tvfm

import android.app.Activity
import android.app.Instrumentation
import android.content.Context
import android.os.Bundle
import android.os.Environment
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.interfaces.RSAPrivateCrtKey
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Checks the parts of the app that need no screen: copying, trash, archives, saving and app extraction.
 *
 * It only touches folders it makes itself (MBFM_Test/auto, and MBFM_Test_auto on a USB drive) and removes them again.
 * Run: adb shell am instrument -w com.mbclone.tvfilemanager.debug/com.mbclone.tvfm.SelfTest
 */
class SelfTest : Instrumentation() {
    private val log = StringBuilder()
    private var failed = 0
    private lateinit var ctx: Context
    private val base = File(Environment.getExternalStorageDirectory(), "MBFM_Test")
    private val auto = File(base, "auto")

    override fun onCreate(args: Bundle?) { super.onCreate(args); start() }

    /** Runs every check and prints one line for each. */
    override fun onStart() {
        ctx = targetContext
        auto.deleteRecursively(); auto.mkdirs()
        copying(auto, "internal")
        Volumes.list(ctx).firstOrNull { it.removable }?.let { v ->
            val d = File(v.root, "MBFM_Test_auto")
            if (d.exists()) say("SKIP usb: ${d.path} already exists") else { d.mkdirs(); try { copying(d, "usb") } finally { d.deleteRecursively() } }
        } ?: say("SKIP usb: no drive")
        trash(); archives(); saving(); media(); documents(); extracting(); keys(); savedKey(); rules(); names(); devices()
        auto.deleteRecursively()
        say(if (failed == 0) "ALL PASSED" else "$failed FAILED")
        finish(if (failed == 0) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply { putString("stream", "\n$log\n") })
    }

    /** Keeps a line for the final report and writes it to MBFM_Test/selftest.txt at once, so progress can be followed. */
    private fun say(s: String) { log.append(s).append('\n'); File(base, "selftest.txt").writeText(log.toString()) }

    /** Runs one check. A check passes when it returns null; otherwise the text says what was wrong. */
    private fun check(name: String, block: () -> String?) {
        val t = System.currentTimeMillis()
        val wrong = try { block() } catch (e: Throwable) { "$e at ${e.stackTrace.firstOrNull { it.className.contains("mbclone") }}" }
        if (wrong != null) failed++
        say("${if (wrong == null) "ok  " else "FAIL"} $name (${System.currentTimeMillis() - t} ms)${if (wrong == null) "" else ": $wrong"}")
    }

    private fun md5(f: File): String { val d = MessageDigest.getInstance("MD5"); f.inputStream().use { i -> val b = ByteArray(65536); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } }; return d.digest().joinToString("") { "%02x".format(it) } }

    /** A fingerprint of a whole folder: every path with the checksum of its content. */
    private fun tree(d: File): Map<String, String> = d.walkTopDown().filter { it.isFile }.associate { it.relativeTo(d).path to md5(it) }

    /** Makes a file of [mb] megabytes with repeatable content that depends on [seed]. */
    private fun make(f: File, mb: Int, seed: Int): File { val r = java.util.Random(seed.toLong()); val b = ByteArray(1 shl 20); f.parentFile!!.mkdirs(); f.outputStream().use { o -> repeat(mb) { r.nextBytes(b); o.write(b) } }; return f }

    /** Files that an interrupted operation left behind. */
    private fun leftovers(d: File) = d.walkTopDown().filter { it.name.startsWith(".mbfm-") }.map { it.name }.toList()

    /** Copy, keep both, replace, skip, move, cancel, rename and delete inside [root]. */
    private fun copying(root: File, where: String) {
        val src = File(root, "src"); val dst = File(root, "dst"); dst.mkdirs()
        make(File(src, "a.bin"), 3, 1); make(File(src, "sub/deep/b.bin"), 1, 2); File(src, "sub/عربي ملف.txt").writeText("مرحبا"); File(src, "empty").mkdirs()
        val want = tree(src)
        fun run(policy: Conflict, move: Boolean = false, from: List<File> = listOf(src), to: File = dst) = OpState().also { Ops(ctx, it).transfer(from, to, move, policy) }
        check("$where: copy a folder") { val s = run(Conflict.KEEP_BOTH); if (s.errors.isNotEmpty()) s.errors.toString() else if (tree(File(dst, "src")) != want) "contents differ" else if (!File(dst, "src/empty").isDirectory) "empty folder missing" else null }
        check("$where: keep both") { val s = run(Conflict.KEEP_BOTH); val d = dst.listFiles()!!.filter { it.isDirectory }; if (s.errors.isNotEmpty()) s.errors.toString() else if (d.size != 2 || d.any { tree(it) != want }) "found ${d.map { it.name }}" else null }
        val one = File(src, "a.bin"); val old = File(dst, "a.bin")
        check("$where: skip keeps the old file") { make(old, 1, 9); val m = md5(old); run(Conflict.SKIP, from = listOf(one)); if (md5(old) == m) null else "old file changed" }
        check("$where: replace") { val s = run(Conflict.REPLACE, from = listOf(one)); if (s.errors.isNotEmpty()) s.errors.toString() else if (md5(old) != md5(one)) "not replaced" else if (leftovers(root).isNotEmpty()) "left ${leftovers(root)}" else null }
        check("$where: cancel a replace") {
            val big = make(File(root, "big/a.bin"), 24, 5); val before = md5(old); val bigSum = md5(big)
            val st = OpState(); val ops = Ops(ctx, st)
            // Cancels as soon as the first bytes are copied, however fast the drive is.
            val watcher = Thread { while (st.doneBytes == 0L) Thread.yield(); st.cancelled = true }.apply { isDaemon = true; start() }
            val stopped = try { ops.transfer(listOf(big), dst, false, Conflict.REPLACE); false } catch (_: CancelledException) { true } finally { watcher.join(1000) }
            if (!stopped) "was not cancelled" else if (md5(old) != before) "old file damaged" else if (md5(big) != bigSum) "source damaged" else if (leftovers(root).isNotEmpty()) "left ${leftovers(root)}" else null
        }
        check("$where: move") { val from = File(root, "mv").apply { mkdirs() }; src.copyRecursively(File(from, "src")); val to = File(root, "mv2").apply { mkdirs() }; val s = run(Conflict.KEEP_BOTH, true, listOf(File(from, "src")), to); if (s.errors.isNotEmpty()) s.errors.toString() else if (File(from, "src").exists()) "source still there" else if (tree(File(to, "src")) != want) "contents differ" else null }
        check("$where: a folder cannot go into itself") { val s = run(Conflict.KEEP_BOTH, false, listOf(src), File(src, "sub")); if (s.errors.isEmpty()) "no error shown" else if (tree(src) != want) "source changed" else null }
        // Android 11 and later refuse to show this folder to other apps, which makes it a safe example of a folder that cannot be read.
        val closed = File(Environment.getExternalStorageDirectory(), "Android/data")
        if (closed.listFiles() == null) check("$where: a folder that cannot be read leaves nothing behind") { val s = run(Conflict.KEEP_BOTH, false, listOf(closed)); if (s.errors.isEmpty()) "no error shown" else if (File(dst, "data").exists()) "empty folder left" else null }
        check("$where: rename") { val f = File(root, "name.txt").apply { writeText("x") }; if (Fs.rename(ctx, f, "new name.txt") && File(root, "new name.txt").readText() == "x" && !f.exists()) null else "failed" }
        check("$where: delete") { val s = OpState(); Ops(ctx, s).delete(listOf(File(dst, "src"))); if (File(dst, "src").exists()) "still there ${s.errors}" else null }
        listOf("src", "dst", "big", "mv", "mv2").forEach { File(root, it).deleteRecursively() }
    }

    /** Puts one own file and folder in the trash, brings one back and erases the other. */
    private fun trash() {
        check("trash: put, restore, erase") {
            val f = File(auto, "bin me.txt").apply { writeText("keep") }; val d = File(auto, "bin dir/x.txt").apply { parentFile!!.mkdirs(); writeText("y") }.parentFile!!
            if (!Trash.put(ctx, f) || !Trash.put(ctx, d)) return@check "put failed"
            if (f.exists() || d.exists()) return@check "still in place"
            val mine = Trash.list(ctx).filter { it.original.startsWith(auto.path) }
            if (mine.size != 2) return@check "listed ${mine.size}"
            if (!Trash.restore(ctx, mine.first { it.original == f.path }) || f.readText() != "keep") return@check "restore failed"
            if (!Trash.erase(ctx, mine.first { it.original == d.path })) return@check "erase failed"
            if (Trash.list(ctx).any { it.original.startsWith(auto.path) }) "left in trash" else null
        }
    }

    /** ZIP round trip, and an archive that tries to write outside its folder. */
    private fun archives() {
        check("zip: make, list, extract") {
            val src = File(auto, "z"); make(File(src, "one.bin"), 2, 3); File(src, "sub/صورة.txt").apply { parentFile!!.mkdirs(); writeText("hi") }
            val zip = File(auto, "t.zip"); val s = OpState(); Ops(ctx, s).zip(listOf(src), zip)
            if (s.errors.isNotEmpty()) return@check s.errors.toString()
            if (Archives.list(zip, null).none { it.name.endsWith("one.bin") }) return@check "list is wrong"
            val out = File(auto, "out").apply { mkdirs() }; val s2 = OpState(); Archives.extract(Ops(ctx, s2), s2, zip, out, null)
            if (s2.errors.isNotEmpty()) s2.errors.toString() else if (tree(File(out, "z")) != tree(src)) "contents differ: ${tree(out).keys}" else null
        }
        check("zip: cannot write outside its folder") {
            val zip = File(auto, "bad.zip"); ZipOutputStream(zip.outputStream()).use { z -> z.putNextEntry(ZipEntry("../../escaped.txt")); z.write(1); z.closeEntry(); z.putNextEntry(ZipEntry("fine.txt")); z.write(1); z.closeEntry() }
            val out = File(auto, "cage/inner").apply { mkdirs() }; val s = OpState(); try { Archives.extract(Ops(ctx, s), s, zip, out, null) } catch (_: Exception) { }
            val esc = listOf(File(auto, "escaped.txt"), File(auto, "cage/escaped.txt"), File(base, "escaped.txt")).filter { it.exists() }
            if (esc.isNotEmpty()) "escaped to $esc" else if (!File(out, "fine.txt").exists()) "good file missing ${s.errors}" else null
        }
    }

    /** Safe saving and text encodings. */
    private fun saving() {
        check("save: replaces, and keeps the original when it fails") {
            val f = File(auto, "doc.txt").apply { writeText("first") }
            Fs.replace(ctx, f) { it.write("second".toByteArray()) }
            if (f.readText() != "second") return@check "not saved"
            val failed = try { Fs.replace(ctx, f) { it.write(1); throw IOException("disk full") }; false } catch (_: IOException) { true }
            if (!failed) "error was hidden" else if (f.readText() != "second") "original lost" else if (leftovers(auto).isNotEmpty()) "left ${leftovers(auto)}" else null
        }
        check("text: encodings survive a save") {
            val samples = listOf("caf\u00e9 \u0645\u0631\u062d\u0628\u0627".toByteArray(), byteArrayOf(0x63, 0x61, 0x66, 0xE9.toByte(), 0x0D, 0x0A, 0x81.toByte()), byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x41, 0, 0x06, 0x06), byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte(), 0x41))
            samples.forEachIndexed { i, b -> val c = TextCodec(); if (!c.encode(c.decode(b)).contentEquals(b)) return@check "sample $i changed" }
            val c = TextCodec(); val s = c.decode(samples[1]) + "\u0645"; if (String(c.encode(s)) == s) null else "new letters lost"
        }
    }

    /** Pictures, and the facts shown in the details panel. */
    private fun media() {
        val m = File(base, "media")
        File(m, "clip.mp4").let { if (!it.exists()) Samples.film(it) }
        check("photo: loads small and the right way up") {
            val a = Thumbs.picture(File(m, "photo-2.jpg"), 480)!!; val b = Thumbs.picture(File(m, "photo-3-turned.jpg"), 480)!!
            if (a.width <= a.height || a.width >= 3000) "photo-2 is ${a.width}x${a.height}" else if (b.height <= b.width) "turned photo is ${b.width}x${b.height}" else if (Thumbs.picture(File(m, "broken.jpg"), 480) != null) "broken file accepted" else null
        }
        check("facts: photo, video, sound, folder") {
            val p = FileFacts.read(ctx, File(m, "photo-1.jpg"), Kind.IMAGE); val v = FileFacts.read(ctx, File(m, "clip.mp4"), Kind.VIDEO); val s = FileFacts.read(ctx, File(m, "tone.wav"), Kind.AUDIO); val d = FileFacts.read(ctx, m, Kind.FOLDER)
            say("     ${p.lines} ${v.lines} picture=${v.picture != null} ${s.lines} ${d.lines}")
            if ("1920" !in p.lines[0] || p.picture == null) "photo" else if ("Length 0:0" !in v.lines[0]) "video" else if ("0:06" !in s.lines[0]) "sound" else null
        }
    }

    /** Reads a Word, an Excel, a CSV and a PDF sample the same way the viewers do. The samples are in MBFM_Test/docs. */
    private fun documents() {
        val d = File(base, "docs")
        if (!File(d, "sample.pdf").exists()) { say("SKIP documents: no samples in ${d.path}"); return }
        check("word: text, bold and Arabic") {
            val p = Office.readDocx(File(d, "sample.docx")).filterIsInstance<Para>().filter { it.runs.isNotEmpty() }
            val t = p.map { x -> x.runs.joinToString("") { it.text } }
            if (t.size != 2) "paragraphs: $t" else if (t[0] != "Word test heading" || !p[0].runs[0].bold) "heading: ${t[0]}" else if ("مرحبا" !in t[1]) "Arabic: ${t[1]}" else null
        }
        check("powerpoint: slides and their text") {
            val f = File(auto, "talk.pptx"); auto.mkdirs(); Samples.slides(f)
            val s = Office.readPptx(f).map { x -> x.blocks.filterIsInstance<Para>().map { p -> p.runs.joinToString("") { it.text } } }
            if (s.size != 3 || s[1] != listOf("Slide number 2", "Some text on it")) "$s" else null
        }
        check("excel: sheet name and cells") {
            val x = Office.readXlsx(File(d, "sample.xlsx")).single()
            val rows = x.rows.map { it.toList() }
            if (x.name != "Prices" || rows != listOf(listOf("Item", "Price"), listOf("Cable", "12.5"), listOf("Remote", "30"))) "${x.name}: $rows" else null
        }
        check("csv: quotes, commas and line breaks") {
            val f = File(auto, "t.csv"); f.writeText("a,\"b, c\"\n\"line1\nline2\",\"say \"\"hi\"\"\"\n")
            val rows = Office.readCsv(f).single().rows.map { it.toList() }
            if (rows != listOf(listOf("a", "b, c"), listOf("line1\nline2", "say \"hi\""))) "$rows" else null
        }
        check("pdf: three pages, and the text is drawn") {
            android.os.ParcelFileDescriptor.open(File(d, "sample.pdf"), android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
                android.graphics.pdf.PdfRenderer(fd).use { r ->
                    val b = android.graphics.Bitmap.createBitmap(595, 842, android.graphics.Bitmap.Config.ARGB_8888); b.eraseColor(android.graphics.Color.WHITE)
                    r.openPage(2).use { it.render(b, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY) }
                    val px = IntArray(595 * 842); b.getPixels(px, 0, 595, 0, 0, 595, 842)
                    val dark = px.count { android.graphics.Color.red(it) < 100 }
                    if (r.pageCount != 3) "${r.pageCount} pages" else if (dark < 500) "page looks empty ($dark dark points)" else null
                }
            }
        }
    }

    /** Extracts a normal and a split app, compares every byte, and checks that a cancelled extract leaves nothing. */
    private fun extracting() {
        val pm = ctx.packageManager; val dir = File(auto, "apps"); val all = pm.getInstalledPackages(0).filter { it.applicationInfo.flags and 1 == 0 }
        val single = all.filter { it.applicationInfo.splitSourceDirs == null && it.packageName != ctx.packageName }.minByOrNull { AppTools.size(it.applicationInfo) }
        val split = all.filter { it.applicationInfo.splitSourceDirs != null }.minByOrNull { AppTools.size(it.applicationInfo) }
        if (single == null) say("SKIP extract: no normal app") else check("extract ${single.packageName}") {
            val f = AppTools.extract(ctx, single, "Test: app/one", dir, { _, _, _ -> }, { false }); say("     ${f.name} ${f.length()}")
            if (f.extension != "apk" || md5(f) != md5(File(single.applicationInfo.sourceDir))) "not identical" else if (pm.getPackageArchiveInfo(f.path, 0)?.packageName != single.packageName) "not readable" else null
        }
        if (split == null) say("SKIP split extract: no split app") else check("extract split ${split.packageName}") {
            val f = AppTools.extract(ctx, split, "Test split", dir, { _, _, _ -> }, { false }); val parts = AppTools.apks(split.applicationInfo)
            ZipFile(f).use { z ->
                val got = z.entries().toList(); say("     ${f.name} ${f.length()} parts=${got.map { it.name }}")
                if (got.size != parts.size) return@check "has ${got.size} of ${parts.size} parts"
                parts.forEach { p -> val d = MessageDigest.getInstance("MD5"); z.getInputStream(z.getEntry(p.name)).use { d.update(it.readBytes()) }; if (d.digest().joinToString("") { "%02x".format(it) } != md5(p)) return@check "${p.name} differs" }
                if (ApkmInstaller.pick(got).size != parts.size) "installer would drop parts" else null
            }
        }
        if (single != null) check("extract: cancel leaves nothing") { val d = File(auto, "apps2"); try { AppTools.extract(ctx, single, "x", d, { _, _, _ -> }, { true }); "not cancelled" } catch (_: CancelledException) { if (d.listFiles().isNullOrEmpty()) null else "left ${d.list()?.toList()}" } }
        check("bundle: parts for other processors are left out") {
            fun e(vararg n: String) = n.map { ZipEntry(it) }
            val mine = android.os.Build.SUPPORTED_ABIS[0].replace('-', '_')
            val a = ApkmInstaller.pick(e("base.apk", "split_config.$mine.apk", "split_config.x86.apk", "split_config.en.apk")).map { it.name }
            val b = ApkmInstaller.pick(e("splits/base-master.apk", "standalones/standalone-x86.apk")).map { it.name }
            if (a != listOf("base.apk", "split_config.$mine.apk", "split_config.en.apk")) "$a" else if (b != listOf("splits/base-master.apk")) "$b" else null
        }
    }

    /** The key must work the same when it is new and when it is read back from storage, as happens on every later use. */
    private fun savedKey() = check("control key: works again after it was saved") {
        Adb.forget(ctx)
        val fresh = Adb.key(ctx); val saved = Adb.key(ctx); val token = ByteArray(20) { (it * 3).toByte() }
        Adb.forget(ctx)
        val back = BigInteger(1, Adb.sign(saved, token)).modPow(Adb.EXPONENT, fresh.modulus).toByteArray()
        if (saved.modulus != fresh.modulus) "a different key came back" else if (!back.copyOfRange(back.size - 20, back.size).contentEquals(token)) "signature" else null
    }

    /** File names with numbers must be ordered the way people count. */
    private fun names() = check("sort: numbers in counting order") {
        val want = listOf("a", "A1", "file 007", "file 8", "note 1.txt", "note 2.txt", "note 10.txt", "note 10b.txt", "z")
        val got = want.shuffled(java.util.Random(3)).sortedWith { a, b -> Util.compareNames(a, b) }
        if (got == want) null else got.toString()
    }

    /** Telling a TV from a phone, for the kinds of devices that exist. */
    private fun devices() = check("device: TV and phone are told apart") {
        fun j(mode: Boolean = false, feature: Boolean = false, touch: Boolean = true, battery: Boolean = true, phone: Boolean = true) = Device.judge(mode, feature, touch, battery, phone)
        val wrong = listOf("Android TV" to j(mode = true, feature = true, touch = false, battery = false, phone = false), "Fire TV" to j(feature = true, battery = false, phone = false),
            "plain box without touch" to j(touch = false, phone = false), "box that calls itself a tablet" to j(battery = false, phone = false),
            "phone" to !j(), "tablet without a SIM" to !j(phone = false)).filter { !it.second }.map { it.first }
        if (wrong.isNotEmpty()) "$wrong" else if (!Device.looksLikeTv(ctx)) "this TV was taken for a phone" else null
    }

    /** The key used for disabling apps: the signature must verify and the public key must follow Android's format. */
    private fun keys() = check("control key: format and signature") {
        val k = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair().private as RSAPrivateCrtKey
        val token = ByteArray(20) { (it * 7).toByte() }
        val back = BigInteger(1, Adb.sign(k, token)).modPow(k.publicExponent, k.modulus).toByteArray()
        if (!back.copyOfRange(back.size - 20, back.size).contentEquals(token) || back.size != 255) return@check "signature"
        val b = ByteBuffer.wrap(android.util.Base64.decode(String(Adb.publicKey(k.modulus, k.publicExponent)).substringBefore(' '), 0)).order(ByteOrder.LITTLE_ENDIAN)
        if (b.capacity() != 524 || b.getInt(0) != 64) return@check "header"
        val n0 = k.modulus.toInt(); if (b.getInt(4) * n0 != -1) return@check "n0inv"
        fun num(at: Int) = BigInteger(1, ByteArray(256) { b.get(at + 255 - it) })
        if (num(8) != k.modulus) "modulus" else if (num(264) != BigInteger.ONE.shiftLeft(4096).mod(k.modulus)) "rr" else if (b.getInt(520) != 65537) "exponent" else null
    }

    /** Apps the device needs must be refused; an ordinary app must not be. */
    private fun rules() = check("disable: protects what the TV needs") {
        val pm = ctx.packageManager
        fun why(p: String) = try { AppTools.whyProtected(ctx, pm.getApplicationInfo(p, 0)) } catch (_: Exception) { "not installed" }
        val home = pm.resolveActivity(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME), 65536)!!.activityInfo.packageName
        val bad = listOf("android", "com.android.systemui", ctx.packageName, home).filter { why(it) == null }
        if (bad.isNotEmpty()) "not protected: $bad" else if (why("com.android.htmlviewer") != null) "htmlviewer: ${why("com.android.htmlviewer")}" else null
    }
}
