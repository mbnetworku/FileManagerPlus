package com.mbclone.tvfm

import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.util.concurrent.Executors

/** Basic text editor for .txt, .log, .json, .xml, .srt and similar files. */
class TextEditorActivity : AppCompatActivity() {
    private lateinit var file: File
    private lateinit var edit: EditText
    private var original = ""
    private val bg = Executors.newSingleThreadExecutor()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        file = File(intent.getStringExtra("path") ?: run { finish(); return })
        val scr = Ui.screen(this, file.name)
        scr.hint.text = file.path
        scr.bar.addView(Ui.button(this, "Save") { save(false) })
        scr.bar.addView(Ui.button(this, "Save and close") { save(true) })
        scr.bar.addView(Ui.button(this, "Close") { tryClose() })
        // The list from the shared screen is replaced by the editor.
        scr.body.removeAllViews()
        edit = EditText(this).apply {
            typeface = Typeface.MONOSPACE; textSize = 13f; gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setTextColor(tint(R.color.text)); background = Glass.panel(this@TextEditorActivity, 22)
            setPadding(Ui.dp(this@TextEditorActivity, 12), Ui.dp(this@TextEditorActivity, 8), Ui.dp(this@TextEditorActivity, 12), Ui.dp(this@TextEditorActivity, 8))
        }
        scr.body.addView(edit, LinearLayout.LayoutParams(-1, -1))
        setContentView(scr.root)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = tryClose()
        })

        if (file.length() > 2 * 1024 * 1024) {      // keep the TV from running out of memory
            Util.toast(this, "File is larger than 2 MB; too big for the editor"); finish(); return
        }
        bg.execute {
            val text = try { codec.decode(file.readBytes()) } catch (e: Throwable) { null }
            runOnUiThread {
                if (text == null) { Util.toast(this, "Cannot read this file"); finish() }
                else { original = text; edit.setText(text) }
            }
        }
    }

    private val codec = TextCodec()

    /** Saves in the background and says whether it worked. */
    private fun save(close: Boolean) {
        val text = edit.text.toString()
        bg.execute {
            try {
                Fs.replace(applicationContext, file) { it.write(codec.encode(text)) }
                runOnUiThread { original = text; Util.toast(this, "Saved"); if (close) finish() }
            } catch (e: Throwable) {
                runOnUiThread { Util.toast(this, "Could not save: ${Ops.explain(e)}") }
            }
        }
    }

    private fun tryClose() {
        if (edit.text.toString() == original) { finish(); return }
        AlertDialog.Builder(this, R.style.DialogTheme).setTitle("Unsaved changes")
            .setMessage("Close without saving?")
            .setNegativeButton("Keep editing", null)
            .setPositiveButton("Discard") { _, _ -> finish() }.showTv()
    }
}

/** Remembers how a text file was stored, so that saving it does not damage letters. */
class TextCodec {
    private var charset = Charsets.UTF_8

    /** Reads UTF-8 and UTF-16. Anything else is read byte for byte, so saving never damages letters it does not know. */
    fun decode(b: ByteArray): String {
        charset = when {
            b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte() -> Charsets.UTF_16LE
            b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte() -> Charsets.UTF_16BE
            else -> try { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(b)); Charsets.UTF_8 } catch (_: java.nio.charset.CharacterCodingException) { Charsets.ISO_8859_1 }
        }
        return String(b, charset)
    }

    /** Writes the text back in the file's own encoding, or in UTF-8 when new letters need it. */
    fun encode(text: String): ByteArray {
        if (!charset.newEncoder().canEncode(text)) charset = Charsets.UTF_8
        return text.toByteArray(charset)
    }
}
