package com.parakey.keyboard

import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.parakey.keyboard.ui.AppColors
import com.parakey.keyboard.ui.colorWithAlpha
import com.parakey.keyboard.ui.dp
import com.parakey.keyboard.ui.face
import com.parakey.keyboard.ui.pressable
import com.parakey.keyboard.ui.roundedDrawable
import com.parakey.keyboard.ui.setRoundedBackground

class TryActivity : android.app.Activity() {

    companion object {
        @Volatile
        var instance: TryActivity? = null
            private set
    }

    private lateinit var colors: AppColors
    private lateinit var settings: SettingsStore
    private var night = false
    private lateinit var message: EditText
    private lateinit var name: EditText
    private lateinit var email: EditText
    private lateinit var password: EditText
    private lateinit var pin: EditText
    private lateinit var status: TextView
    private lateinit var scroll: ScrollView
    private lateinit var clearButton: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        settings = SettingsStore(this)
        night = AppColors.isNight(this, settings)
        setTheme(if (night) R.style.Theme_Parakey_Dark else R.style.Theme_Parakey)
        super.onCreate(savedInstanceState)
        instance = this
        colors = AppColors.of(settings, night)
        buildUi()
        configureWindow()
        handleFocusIntent()
    }

    private fun configureWindow() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.decorView.post {
                val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                window.insetsController?.setSystemBarsAppearance(if (night) 0 else mask, mask)
            }
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE,
        )
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent?.getStringExtra("action") == "clear") {
            debugClickClear()
            return
        }
        intent?.getStringExtra("focus")?.let { debugFocus(it) }
    }

    fun debugClickClear(): Boolean {
        if (!::clearButton.isInitialized) return false
        clearButton.performClick()
        return true
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun debugFocus(which: String): Boolean {
        val field = when (which) {
            "message" -> message
            "name" -> name
            "email" -> email
            "password" -> password
            "pin" -> pin
            else -> return false
        }
        field.post {
            field.requestRectangleOnScreen(Rect(0, 0, field.width, field.height), true)
            field.requestFocus()
            field.setSelection(field.text.length)
            getSystemService(InputMethodManager::class.java)?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
        }
        getSystemService(InputMethodManager::class.java)?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
        return true
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(colors.background)
        }
        setContentView(root)
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                val ime = insets.getInsets(WindowInsets.Type.ime()).bottom
                view.setPadding(0, bars.top, 0, maxOf(bars.bottom, ime))
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            }
            insets
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(16), dp(10))
            setBackgroundColor(colors.background)
        }
        val back = text("←", 24f, colors.text, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(2), dp(8), dp(2))
            setOnClickListener { finish() }
        }
        topBar.addView(back, LinearLayout.LayoutParams(dp(40), dp(40)))
        val titles = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, 0, 0)
        }
        titles.addView(text("Test pad", 18f, colors.text, bold = true))
        titles.addView(text("Parakey keyboard", 13f, colors.muted))
        topBar.addView(titles, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(topBar, LinearLayout.LayoutParams(-1, -2))

        scroll = ScrollView(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(20))
        }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))

        content.addView(text("Send a message", 26f, colors.text, bold = true))
        content.addView(text(
            "Tap the mic and speak. Tap the square to finish or × to cancel. You can keep typing.",
            14f,
            colors.muted,
        ).apply { setPadding(0, dp(5), 0, dp(12)) })

        val messageCard = card()
        message = field(
            id = R.id.field_message,
            hint = "Write something…",
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES,
            minLines = 7,
            singleLine = false,
        )
        message.contentDescription = "message field"
        messageCard.addView(fieldLabel("Message"))
        messageCard.addView(message)
        content.addView(messageCard)

        content.addView(section("Privacy check"))
        val passwordCard = card()
        passwordCard.addView(fieldLabel("Password field"))
        password = field(
            id = R.id.field_password,
            hint = "The mic is disabled here",
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            minLines = 1,
            singleLine = true,
        )
        password.contentDescription = "password field"
        password.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        passwordCard.addView(password)
        passwordCard.addView(text(
            "Password fields never offer voice typing. This is a privacy guard, not a setting.",
            13f,
            colors.muted,
        ).apply { setPadding(0, dp(7), 0, 0) })
        passwordCard.addView(fieldLabel("PIN / number field", top = 12))
        pin = field(
            id = R.id.field_pin,
            hint = "4-digit PIN",
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
            minLines = 1,
            singleLine = true,
        )
        pin.contentDescription = "PIN field"
        pin.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        passwordCard.addView(pin)
        passwordCard.addView(text(
            "PINs use a digits-only pad. Voice, suggestions and clipboard history stay hidden.",
            13f,
            colors.muted,
        ).apply { setPadding(0, dp(7), 0, 0) })
        content.addView(passwordCard)

        content.addView(section("Contact form"))
        val formCard = card()
        formCard.addView(fieldLabel("Name"))
        name = field(
            id = R.id.field_name,
            hint = "Jordan Lee",
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS,
            minLines = 1,
            singleLine = true,
        )
        name.contentDescription = "name field"
        name.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_NEXT
        formCard.addView(name)
        formCard.addView(fieldLabel("Email", top = 10))
        email = field(
            id = R.id.field_email,
            hint = "jordan@example.com",
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            minLines = 1,
            singleLine = true,
        )
        email.contentDescription = "email field"
        email.imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
        formCard.addView(email)
        content.addView(formCard)

        val bottom = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, 0)
        }
        status = text("Ready", 13f, colors.muted).apply {
            id = R.id.status_text
        }
        bottom.addView(status, LinearLayout.LayoutParams(0, -2, 1f))
        clearButton = text("Clear all", 14f, colors.accent, bold = true).apply {
            id = R.id.btn_clear
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(9), dp(14), dp(9))
            setRoundedBackground(colorWithAlpha(colors.accent, 20), 10f)
            pressable()
            setOnClickListener {
                message.setText("")
                name.setText("")
                email.setText("")
                password.setText("")
                pin.setText("")
                focusField(message)
            }
        }
        bottom.addView(clearButton)
        content.addView(bottom)
    }

    private fun handleFocusIntent() {
        val which = intent?.getStringExtra("focus") ?: "message"
        val field = when (which) {
            "password" -> password
            "pin" -> pin
            "name" -> name
            "email" -> email
            else -> message
        }
        field.postDelayed({ focusField(field) }, 350)
    }

    private fun focusField(field: EditText) {
        field.requestFocus()
        field.setSelection(field.text.length)
        val imm = getSystemService(InputMethodManager::class.java)
        imm?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
        status.text = "Keyboard: Parakey · field focused"
    }

    private fun fieldLabel(text: String, top: Int = 0): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(colors.muted)
            textSize = 13f
            typeface = context.face(true)
            setPadding(0, dp(top.toFloat()), 0, dp(5))
        }

    private fun section(text: String): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(colors.text)
            textSize = 19f
            typeface = context.face(true)
            setPadding(dp(4), dp(22), dp(4), dp(10))
        }

    private fun card(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(15), dp(14), dp(15), dp(14))
            background = roundedDrawable(this@TryActivity, colors.card, 20f)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }

    private fun field(
        id: Int,
        hint: String,
        inputType: Int,
        minLines: Int,
        singleLine: Boolean,
    ): EditText =
        EditText(this).apply {
            this.id = id
            this.hint = hint
            // Configure single-line mode before the input type so the password
            // variation is not lost by TextView's single-line flag handling.
            this.isSingleLine = singleLine
            this.inputType = inputType
            this.minLines = minLines
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setHintTextColor(colors.muted)
            setTextColor(colors.text)
            textSize = 16f
            gravity = if (singleLine) Gravity.CENTER_VERTICAL else Gravity.TOP or Gravity.START
            setPadding(dp(12), dp(10), dp(12), dp(10))
            setRoundedBackground(colors.background, 12f)
            typeface = context.face()
            if (!singleLine) {
                layoutParams = LinearLayout.LayoutParams(-1, -2)
                setLines(minLines)
            }
        }

    private fun text(text: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(color)
            textSize = sizeSp
            typeface = context.face(bold)
            includeFontPadding = false
        }
}
