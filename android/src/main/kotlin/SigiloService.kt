package sigilo.keyboard

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import sigilo.engine.Rules
import sigilo.engine.Typist

class SigiloService : InputMethodService(), KeyboardView.Host {
    private lateinit var settings: Settings
    private lateinit var typist: Typist
    private var look: List<Any> = emptyList()
    private var keyboard: KeyboardView? = null
    private var emojis: EmojiView? = null

    override fun onCreate() {
        super.onCreate()
        settings = Settings(this)
        prepare()
        // The settings have a field to try the keyboard, so they can change while it is open.
        settings.watch { if (isInputViewShown) currentInputEditorInfo?.let { if (renew(it)) keyboard?.start(padOf(it), it) } }
    }

    /** With the settings as they are now. */
    private fun prepare() {
        look = settings.look
        typist = Typist(InputField({ currentInputConnection }, ::sendDownUpKeyEvents), settings.layout)
        wake()
    }

    /** Gives the typist the dictionaries: at once if they are read, or when they are. */
    private fun wake() = Brain.load(this) {
        if (typist.engine !== it && it.layout.rows == typist.layout.rows) { typist.engine = it; keyboard?.refresh() }
    }

    /** Puts the settings to work if they changed. */
    private fun renew(info: EditorInfo): Boolean {
        if (look == settings.look) return false
        edit { typist.leave() }
        prepare()
        typist.start(rulesOf(info))
        if (keyboard != null) setInputView(onCreateInputView())
        return true
    }

    override fun onCreateInputView(): View {
        val colors = Colors.of(this, settings.theme)
        val keys = KeyboardView(this, typist, settings, colors, this)
        val pictures = EmojiView(this, colors, keys.wantedHeight, this).apply { visibility = View.GONE }
        keyboard = keys
        emojis = pictures
        paintBar(colors)
        return FrameLayout(this).apply {
            setBackgroundColor(colors.panel)
            addView(keys, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, keys.wantedHeight))
            addView(pictures, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, keys.wantedHeight))
            // Above the phone's own buttons, which Android draws over the keyboard's window.
            setOnApplyWindowInsetsListener { v, insets ->
                @Suppress("DEPRECATION")
                val bottom = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsets.Type.navigationBars()).bottom else insets.systemWindowInsetBottom
                if (v.paddingBottom != bottom) {
                    v.setPadding(0, 0, 0, bottom)
                    // This can come halfway through measuring the window, which then keeps its old height: after a
                    // restart, the lock screen has no buttons and the next screen does.
                    v.post(v::requestLayout)
                }
                insets
            }
            // A view put in later, after changing the settings, isn't told about them unless it asks.
            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = v.requestApplyInsets()
                override fun onViewDetachedFromWindow(v: View) {}
            })
        }
    }

    @Suppress("DEPRECATION")
    private fun paintBar(colors: Colors) {
        val w = window.window ?: return
        w.navigationBarColor = if (Build.VERSION.SDK_INT >= 35) Color.TRANSPARENT else colors.panel
        if (Build.VERSION.SDK_INT >= 29) w.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 30) {
            val light = WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            w.insetsController?.setSystemBarsAppearance(if (colors.light) light else 0, light)
        } else {
            val flag = View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            w.decorView.systemUiVisibility = w.decorView.systemUiVisibility.let { if (colors.light) it or flag else it and flag.inv() }
        }
    }

    override fun onStartInput(info: EditorInfo, restarting: Boolean) {
        super.onStartInput(info, restarting)
        if (!renew(info)) typist.start(rulesOf(info))
        wake()
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        renew(info) // the field can be the same one as before going to the settings
        if (!restarting) showEmojis(false)
        keyboard?.start(padOf(info), info)
    }

    override fun onFinishInput() {
        super.onFinishInput()
        save()
    }

    private fun save() {
        Brain.save(this)
        settings.count(typist.tally)
        typist.tally = Typist.Tally()
    }

    override fun onWindowHidden() {
        super.onWindowHidden()
        keyboard?.letGo()
        save()
    }

    override fun onUpdateSelection(oldStart: Int, oldEnd: Int, start: Int, end: Int, composingStart: Int, composingEnd: Int) {
        super.onUpdateSelection(oldStart, oldEnd, start, end, composingStart, composingEnd)
        typist.moved(start != end || (composingEnd >= 0 && start != composingEnd))
        keyboard?.refresh()
    }

    /** The app's field stays in sight, lying down too. */
    override fun onEvaluateFullscreenMode() = false

    override fun onConfigurationChanged(newConfig: Configuration) {
        keyboard?.letGo()
        super.onConfigurationChanged(newConfig)
    }

    // What the keys ask for

    override fun edit(change: () -> Unit) {
        val c = currentInputConnection
        c?.beginBatchEdit()
        try { change() } finally { c?.endBatchEdit() }
    }

    override fun enter() {
        val info = currentInputEditorInfo ?: return
        edit { typist.finish() }
        val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
        when {
            info.inputType == InputType.TYPE_NULL -> sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
            info.actionLabel != null -> currentInputConnection?.performEditorAction(info.actionId)
            hasAction(info) -> currentInputConnection?.performEditorAction(action)
            else -> { currentInputConnection?.commitText("\n", 1); typist.moved(false) }
        }
    }

    override fun moveCursor(steps: Int) {
        edit { typist.leave() }
        repeat(kotlin.math.abs(steps)) {
            // At the end of the text, the arrow would jump to another part of the app.
            val c = currentInputConnection ?: return
            val more = if (steps < 0) c.getTextBeforeCursor(1, 0) else c.getTextAfterCursor(1, 0)
            if (!more.isNullOrEmpty()) sendDownUpKeyEvents(if (steps < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
        }
    }

    override fun pickKeyboard() = getSystemService(InputMethodManager::class.java).showInputMethodPicker()

    override fun openSettings() {
        requestHideSelf(0)
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun showEmojis(on: Boolean) {
        if (on) emojis?.open()
        emojis?.visibility = if (on) View.VISIBLE else View.GONE
        keyboard?.visibility = if (on) View.INVISIBLE else View.VISIBLE
        keyboard?.refresh()
    }

    override fun emoji(text: String) {
        edit { typist.insert(text) }
        if (typist.rules.learn) Brain.usedEmoji(text)
    }

    override fun eraseEmoji() = edit { typist.eraseLetter() }

    companion object {
        fun hasAction(info: EditorInfo): Boolean {
            val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
            return info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION == 0 && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED
        }

        fun padOf(info: EditorInfo): Pad? = when (info.inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER -> Pad.NUMBER
            InputType.TYPE_CLASS_PHONE -> Pad.PHONE
            InputType.TYPE_CLASS_DATETIME -> Pad.DATE
            else -> null
        }

        /** Why there is nothing to suggest in a field, or 0 if there should be. */
        fun silenceOf(info: EditorInfo): Int {
            val type = info.inputType
            val variation = type and InputType.TYPE_MASK_VARIATION
            return when (type and InputType.TYPE_MASK_CLASS) {
                InputType.TYPE_CLASS_TEXT -> when {
                    variation == InputType.TYPE_TEXT_VARIATION_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                        variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> R.string.quiet_password
                    type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0 -> R.string.quiet_app
                    else -> 0
                }
                InputType.TYPE_CLASS_NUMBER -> if (variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD) R.string.quiet_password else 0
                InputType.TYPE_NULL -> R.string.quiet_app
                else -> 0
            }
        }

        /** What each kind of field allows. Anything that isn't plainly text is treated as a secret. */
        fun rulesOf(info: EditorInfo): Rules {
            val type = info.inputType
            if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return Rules.SECRET
            val variation = type and InputType.TYPE_MASK_VARIATION
            fun has(flag: Int) = type and flag != 0
            if (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) return Rules.SECRET
            val address = variation == InputType.TYPE_TEXT_VARIATION_URI || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
            val quiet = has(InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
            return Rules(
                help = !quiet,
                correct = !address && !quiet && !has(InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE),
                learn = !address && !quiet && info.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0,
                capitals = when {
                    address -> Rules.Capitals.NONE
                    has(InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS) -> Rules.Capitals.ALL
                    has(InputType.TYPE_TEXT_FLAG_CAP_WORDS) -> Rules.Capitals.WORDS
                    has(InputType.TYPE_TEXT_FLAG_CAP_SENTENCES) -> Rules.Capitals.SENTENCES
                    else -> Rules.Capitals.NONE
                },
            )
        }
    }
}
