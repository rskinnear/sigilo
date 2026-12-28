package sigilo.keyboard

import android.icu.text.BreakIterator
import android.os.Build
import android.view.KeyEvent
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import sigilo.engine.Field

/** The field of the app being written in. It only ever looks at the few letters around the cursor. */
class InputField(private val connection: () -> InputConnection?, private val key: (Int) -> Unit) : Field {
    override fun before(length: Int) = if (length == 0) "" else connection()?.getTextBeforeCursor(length, 0)?.toString() ?: ""
    override fun after(length: Int) = connection()?.getTextAfterCursor(length, 0)?.toString() ?: ""
    override fun compose(text: String) { connection()?.setComposingText(text, 1) }
    override fun commit(text: String) { connection()?.commitText(text, 1) }
    override fun settle() { connection()?.finishComposingText() }
    override fun erase(length: Int) { connection()?.deleteSurroundingText(length, 0) }

    override fun eraseOne(): Boolean {
        val c = connection() ?: return true
        if (!c.getSelectedText(0).isNullOrEmpty()) { c.commitText("", 1); return false }
        val text = before(40)
        // Some apps, like terminals, don't say what they have written. They do understand the key.
        if (text.isEmpty()) { key(KeyEvent.KEYCODE_DEL); return true }
        val characters = BreakIterator.getCharacterInstance().apply { setText(text) }
        characters.last()
        val start = characters.previous().coerceAtLeast(0)
        c.deleteSurroundingText(text.length - start, 0)
        return true
    }

    override fun reopen(length: Int) {
        val c = connection() ?: return
        val cursor = cursor(c)
        if (cursor >= length && c.setComposingRegion(cursor - length, cursor)) return
        val word = before(length)
        c.deleteSurroundingText(length, 0)
        c.setComposingText(word, 1)
    }

    private fun cursor(c: InputConnection): Int {
        if (Build.VERSION.SDK_INT >= 31) c.getSurroundingText(1, 1, 0)?.let { if (it.offset >= 0) return it.offset + it.selectionStart }
        return c.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 1 }, 0)?.let { it.startOffset + it.selectionStart } ?: -1
    }
}
