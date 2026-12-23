package com.parakey.keyboard

import android.Manifest
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.parakey.keyboard.keyboard.KeyboardView
import com.parakey.keyboard.keyboard.KeyboardTheme
import com.parakey.keyboard.ui.colorWithAlpha
import com.parakey.keyboard.ui.dp
import com.parakey.keyboard.ui.roundedDrawable
import com.parakey.keyboard.ui.setRoundedBackground
import com.parakey.keyboard.update.UpdateChecker
import com.parakey.keyboard.update.UpdateDownloader
import com.parakey.keyboard.update.UpdateFileProvider
import com.parakey.keyboard.update.UpdateInfo
import java.io.File
import com.parakey.keyboard.voice.ModelDownloader
import com.parakey.keyboard.voice.ModelRepository
import com.parakey.keyboard.voice.ParakeetEngine

class MainActivity : android.app.Activity() {

    private data class AppColors(
        val background: Int,
        val card: Int,
        val text: Int,
        val muted: Int,
        val border: Int,
        val accent: Int,
        val onAccent: Int,
        val danger: Int,
        val warning: Int,
    )

    private data class StepRefs(
        val status: TextView,
        val primary: TextView,
        val secondary: TextView?,
        val note: TextView?,
        val progress: ProgressBar?,
    )

    private lateinit var settings: SettingsStore
    private lateinit var repository: ModelRepository
    private lateinit var colors: AppColors
    private lateinit var downloader: ModelDownloader
    private val updateChecker by lazy { UpdateChecker(this) }
    private val updateDownloader by lazy { UpdateDownloader(this) }
    private var updateStatus: TextView? = null
    private var updateAction: TextView? = null
    private var availableUpdate: UpdateInfo? = null
    private var checkingUpdate = false
    private var downloadingUpdate = false
    private var night = false
    private var downloading = false

    private lateinit var setupDetails: LinearLayout
    private lateinit var setupTitle: TextView
    private lateinit var setupSummary: TextView
    private lateinit var preview: KeyboardView
    private var setupExpanded = false
    private lateinit var stepEnable: StepRefs
    private lateinit var stepModel: StepRefs
    private lateinit var stepMic: StepRefs
    private lateinit var tryField: EditText
    private var personalCount: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        settings = SettingsStore(this)
        if (savedInstanceState == null) intent?.getStringExtra("theme")?.let { settings.theme = it }
        night = when (settings.theme) {
            "dark", "amoled" -> true
            "light" -> false
            else -> (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
        setTheme(if (night) R.style.Theme_Parakey_Dark else R.style.Theme_Parakey)
        super.onCreate(savedInstanceState)
        colors = appColors(night, settings.accent)
        repository = ModelRepository(this)
        downloader = ModelDownloader(this)
        setupExpanded = savedInstanceState?.getBoolean("setupExpanded") == true
        buildUi()
        configureWindow()
        refreshSetup()
        if (!settings.hasCompletedOnboarding) {
            settings.hasCompletedOnboarding = true
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("setupExpanded", setupExpanded)
        super.onSaveInstanceState(outState)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        val next = intent?.getStringExtra("theme") ?: return
        val nextAccent = intent?.getStringExtra("accent") ?: settings.accent
        if (settings.theme != next || settings.accent != nextAccent) {
            settings.theme = next
            settings.accent = nextAccent
            recreate()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshSetup()
        if (settings.autoUpdateCheck && !checkingUpdate && !downloadingUpdate) {
            val day = 24L * 60L * 60L * 1000L
            if (System.currentTimeMillis() - settings.lastUpdateCheck > day) {
                checkForUpdates(silent = true)
            }
        }
    }

    override fun onDestroy() {
        downloader.cancel()
        updateDownloader.cancel()
        super.onDestroy()
    }

    private fun configureWindow() {
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            window.decorView.post {
                val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                    WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                window.insetsController?.setSystemBarsAppearance(if (night) 0 else mask, mask)
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                (if (night) 0 else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR)
        }
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
    }

    private fun appColors(dark: Boolean, accentName: String = "mint"): AppColors {
        val accent = KeyboardTheme.accentPalette(accentName, dark)
        val amoled = dark && settings.theme == "amoled"
        return if (dark) {
            AppColors(
                background = if (amoled) Color.BLACK else Color.rgb(22, 24, 30),
                card = if (amoled) Color.rgb(10, 10, 10) else Color.rgb(34, 37, 45),
                text = Color.rgb(241, 245, 249),
                muted = Color.rgb(148, 163, 184),
                border = if (amoled) Color.rgb(40, 40, 40) else Color.rgb(51, 65, 85),
                accent = accent.color,
                onAccent = accent.onColor,
                danger = Color.rgb(251, 113, 133),
                warning = Color.rgb(251, 191, 36),
            )
        } else {
            AppColors(
                background = Color.rgb(242, 244, 247),
                card = Color.WHITE,
                text = Color.rgb(22, 24, 30),
                muted = Color.rgb(83, 96, 112),
                border = Color.rgb(226, 232, 240),
                accent = accent.color,
                onAccent = accent.onColor,
                danger = Color.rgb(225, 29, 72),
                warning = Color.rgb(146, 64, 14),
            )
        }
    }

    private fun buildUi() {
        val root = FrameLayout(this)
        root.setBackgroundColor(colors.background)
        val scroll = ScrollView(this)
        scroll.id = R.id.settings_scroll
        scroll.isFillViewport = true
        scroll.isVerticalScrollBarEnabled = false
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val inset = maxOf(dp(16), (resources.displayMetrics.widthPixels - dp(520))/2)
            setPadding(inset, dp(10), inset, dp(28))
        }
        scroll.addView(content, LinearLayout.LayoutParams(-1, -2))
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)

        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                view.setPadding(0, bars.top, 0, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            }
            insets
        }

        content.addView(buildHeader())
        setupDetails = LinearLayout(this).apply {
            id = R.id.setup_details
            orientation = LinearLayout.VERTICAL
            visibility = if (setupExpanded) View.VISIBLE else View.GONE
        }
        content.addView(setupRow())
        content.addView(setupDetails)
        stepEnable = addStepCard(
            setupDetails,
            number = 1,
            title = "Enable the keyboard",
            description = "Enable Parakey in Android, then select it in the keyboard picker.",
            primaryText = "Enable keyboard",
            primaryAction = { openKeyboardSettings() },
            secondaryText = "Choose keyboard",
            secondaryAction = { showKeyboardPicker() },
        )
        val modelExtra = buildModelExtra()
        stepModel = addStepCard(
            setupDetails,
            number = 2,
            title = "Add the speech model",
            description = "Download Parakeet once to dictate offline.",
            primaryText = "Download model",
            primaryAction = { onModelAction() },
            secondaryText = "Re-download",
            secondaryAction = { reinstallModel() },
            extra = modelExtra.first,
        )
        stepMic = addStepCard(
            setupDetails,
            number = 3,
            title = "Allow the microphone",
            description = "Used only when you dictate. Disabled in password fields.",
            primaryText = "Allow microphone",
            primaryAction = { onMicrophoneAction() },
        )

        content.addView(sectionLabel("Appearance"))
        content.addView(buildThemeCard())
        addPreferences(content)
        content.addView(sectionLabel("Try the keyboard"))
        content.addView(buildTryCard())
        content.addView(sectionLabel("Updates"))
        content.addView(buildUpdateCard())
        content.addView(buildFooter())
    }

    private fun openTestPad() = startActivity(Intent(this, TryActivity::class.java))

    private fun buildHeader() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(4), dp(6), 0, dp(15))
        addView(appText("Parakey", 30f, colors.text, true).apply {
            letterSpacing = -.035f
        }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(appText("Test pad", 14f, colors.accent, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(18), 0, dp(18), 0)
            setRoundedBackground(colorWithAlpha(colors.accent, 22), 24f, colorWithAlpha(colors.accent, 28))
            setOnClickListener { openTestPad() }
        }, LinearLayout.LayoutParams(-2, dp(48)))
    }

    private fun setupRow() = LinearLayout(this).apply {
        id = R.id.setup_row
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(15), dp(18), dp(15))
        setRoundedBackground(colors.card, 20f, colorWithAlpha(colors.accent, 24))
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_keyboard)
            setColorFilter(colors.accent)
        }, LinearLayout.LayoutParams(dp(26), dp(26)))
        val labels = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setupTitle = appText("", 16f, colors.text, true)
            setupSummary = appText("", 13f, colors.muted).apply { setPadding(0, dp(4), 0, 0) }
            addView(setupTitle)
            addView(setupSummary)
        }
        addView(labels, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(14) })
        val arrow = appText("›", 25f, colors.muted).apply { rotation = if (setupExpanded) 270f else 90f }
        arrow.gravity = Gravity.CENTER
        addView(arrow, LinearLayout.LayoutParams(dp(26), dp(32)))
        setOnClickListener {
            setupExpanded = !setupExpanded
            arrow.rotation = if (setupExpanded) 270f else 90f
            setupDetails.visibility = if (setupExpanded) View.VISIBLE else View.GONE
        }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }
    }

    private fun sectionLabel(text: String) = appText(text, 17f, colors.text, true).apply {
        setPadding(dp(5), dp(20), dp(5), dp(10))
    }

    private fun group() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(5), dp(16), dp(5))
        setRoundedBackground(colors.card, 20f)
    }

    private fun addStepCard(
        parent: LinearLayout,
        number: Int,
        title: String,
        description: String,
        primaryText: String,
        primaryAction: () -> Unit,
        secondaryText: String? = null,
        secondaryAction: (() -> Unit)? = null,
        extra: View? = null,
    ): StepRefs {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(14))
            background = roundedDrawable(this@MainActivity, colors.card, 20f)
        }
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val numberView = appText(number.toString(), 12f, colors.accent, bold = true).apply {
            gravity = Gravity.CENTER
            setRoundedBackground(colorWithAlpha(colors.accent, 28), 50f)
        }
        titleRow.addView(numberView, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(10) })
        titleRow.addView(appText(title, 16f, colors.text, bold = true), LinearLayout.LayoutParams(0, -2, 1f))
        val status = appText("CHECKING", 9f, colors.muted, bold = true).apply {
            letterSpacing = 0.06f
            setPadding(dp(9), dp(4), dp(9), dp(4))
            setRoundedBackground(colorWithAlpha(colors.muted, 22), 50f)
        }
        titleRow.addView(status, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        card.addView(titleRow)
        card.addView(appText(description, 12.5f, colors.muted).apply {
            setPadding(0, dp(9), 0, 0)
            setLineSpacing(dp(2).toFloat(), 1f)
        })

        val note: TextView?
        val progress: ProgressBar?
        if (extra is LinearLayout && extra.tag == "model_extra") {
            progress = extra.getChildAt(0) as ProgressBar
            note = extra.getChildAt(1) as TextView
            card.addView(extra)
        } else {
            progress = null
            note = null
            if (extra != null) card.addView(extra)
        }

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(13), 0, 0)
        }
        val primary = appText(primaryText, 13f, colors.onAccent, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setRoundedBackground(colors.accent, 12f, rippleColor = colorWithAlpha(colors.onAccent, 35))
            isClickable = true
            isFocusable = true
            setOnClickListener { primaryAction() }
        }
        actions.addView(primary, LinearLayout.LayoutParams(-2, -2))
        val secondary = if (secondaryText != null) {
            appText(secondaryText, 12f, colors.accent, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(10), dp(4), dp(10))
                isClickable = true
                isFocusable = true
                setOnClickListener { secondaryAction?.invoke() }
            }
        } else null
        if (secondary != null) {
            actions.addView(secondary, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(4) })
        }
        card.addView(actions)

        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        return StepRefs(status, primary, secondary, note, progress)
    }

    private fun buildModelExtra(): Pair<View, TextView> {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            tag = "model_extra"
            setPadding(0, dp(10), 0, 0)
        }
        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(colors.accent)
            visibility = View.GONE
        }
        val note = appText("One-time 126 MB download · CC-BY-4.0 · works offline", 10.5f, colors.muted)
        box.addView(progress, LinearLayout.LayoutParams(-1, dp(4)).apply { bottomMargin = dp(7) })
        box.addView(note)
        return box to note
    }

    private fun buildTryCard(): View {
        val card = group()
        card.addView(appText(
            "Tap the mic, speak when you see Listening, then tap the square to insert. Tap × to cancel.",
            12.5f,
            colors.muted,
        ).apply { setPadding(0, dp(5), 0, dp(11)) })
        tryField = EditText(this).apply {
            id = R.id.field_home_try
            hint = "Type here, or dictate with your voice…"
            setHintTextColor(colors.muted)
            setTextColor(colors.text)
            textSize = 16f
            minLines = 3
            maxLines = 5
            gravity = Gravity.TOP or Gravity.START
            inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setPadding(dp(13), dp(12), dp(13), dp(12))
            setRoundedBackground(colors.background, 12f)
        }
        card.addView(tryField, LinearLayout.LayoutParams(-1, -2))
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(12), 0, 0)
        }
        val clear = appText("Clear", 12f, colors.muted, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener {
                tryField.setText("")
            }
        }
        buttons.addView(clear, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(2) })
        card.addView(buttons)
        return card.apply {
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
    }

    private fun toggleRow(label: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(0, dp(11), 0, dp(11))
            setRoundedBackground(Color.TRANSPARENT, 10f, colorWithAlpha(colors.accent, 25))
        }
        val labels = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(appText(label, 16f, colors.text))
            if (description.isNotEmpty()) addView(appText(description, 13f, colors.muted).apply {
                setPadding(0, dp(4), 0, 0)
                setLineSpacing(dp(2).toFloat(), 1f)
            })
        }
        row.addView(labels, LinearLayout.LayoutParams(0, -2, 1f))
        val control = Switch(this).apply {
            isChecked = checked
            contentDescription = label
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            thumbTintList = android.content.res.ColorStateList(states, intArrayOf(colors.accent, colors.muted))
            trackTintList = android.content.res.ColorStateList(states,
                intArrayOf(colorWithAlpha(colors.accent, 90), colorWithAlpha(colors.muted, 50)))
            setOnCheckedChangeListener { _, value -> onChange(value) }
        }
        row.addView(control, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(14) })
        row.setOnClickListener { control.toggle() }
        return row
    }

    private fun choiceRow(labels: List<String>, selected: Int, change: (Int) -> Unit): LinearLayout {
        val row = LinearLayout(this).apply {
            setRoundedBackground(colors.background, 15f)
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        fun select(index: Int) {
            for (i in 0 until row.childCount) {
                val button = row.getChildAt(i) as TextView
                button.isSelected = i == index
                button.setTextColor(if (button.isSelected) colors.text else colors.muted)
                button.setRoundedBackground(if (button.isSelected) colors.card else Color.TRANSPARENT, 12f)
            }
        }
        for ((index, label) in labels.withIndex()) {
            val button = appText(label, 14f, colors.text, true).apply {
                gravity = Gravity.CENTER
                minimumHeight = dp(48)
                setOnClickListener {
                    select(index)
                    change(index)
                }
            }
            row.addView(button, LinearLayout.LayoutParams(0, -2, 1f))
        }
        select(selected)
        return row
    }

    private fun sizeControl(label: String, initial: Int, min: Int, max: Int,
        step: Int = 5, unit: String = "%", change: (Int) -> Unit): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val title = LinearLayout(this)
        val percent = java.text.NumberFormat.getPercentInstance()
        fun display(n: Int) = if (unit == "%") percent.format(n / 100.0) else "$n $unit"
        val value = appText(display(initial), 14f, colors.accent, true)
        title.addView(appText(label, 16f, colors.text), LinearLayout.LayoutParams(0, -2, 1f))
        title.addView(value)
        box.addView(title)
        box.addView(SeekBar(this).apply {
            contentDescription = label
            this.max = (max - min) / step
            progress = (initial - min) / step
            thumbTintList = android.content.res.ColorStateList.valueOf(colors.accent)
            progressTintList = thumbTintList
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    val next = min + step * progress
                    value.text = display(next)
                    change(next)
                }
                override fun onStartTrackingTouch(bar: SeekBar) = Unit
                override fun onStopTrackingTouch(bar: SeekBar) = Unit
            })
        }, LinearLayout.LayoutParams(-1, dp(48)))
        return box
    }

    private fun addPreferences(content: LinearLayout) {
        fun section(title: String): LinearLayout {
            content.addView(sectionLabel(title))
            return group().also { content.addView(it) }
        }
        fun layoutChanged() {
            refreshPreview()
            ParakeyImeService.instance?.applyAppearance()
        }
        val layout = section("Layout")
        val position = choiceRow(listOf("Left", "Centre", "Right"), settings.alignment + 1) {
            settings.alignment = it - 1
            layoutChanged()
        }
        val widthControl = sizeControl("Width", settings.widthPercent, 75, 100) {
            settings.widthPercent = it
            position.visibility = if (it == 100) View.GONE else View.VISIBLE
            layoutChanged()
        }
        val modeNote = appText("", 13f, colors.muted).apply { setPadding(0, dp(6), 0, dp(8)) }
        fun showMode() {
            val docked = settings.layoutMode == 0
            widthControl.visibility = if (docked) View.VISIBLE else View.GONE
            position.visibility = if (docked && settings.widthPercent < 100) View.VISIBLE else View.GONE
            modeNote.visibility = if (docked) View.GONE else View.VISIBLE
            modeNote.text = if (settings.layoutMode == 1) "Splits on wide screens. Turn your phone sideways to try it."
                else "Drag the top handle to move. Number pads and passwords stay docked."
        }
        layout.addView(choiceRow(listOf("Docked", "Split", "Floating"), settings.layoutMode) {
            settings.layoutMode = it
            showMode()
            layoutChanged()
        })
        layout.addView(modeNote)
        layout.addView(sizeControl("Height", settings.heightPercent, 80, 125) {
            settings.heightPercent = it
            layoutChanged()
        })
        layout.addView(widthControl)
        layout.addView(position)
        showMode()
        layout.addView(toggleRow("Number row", "", settings.numberRowEnabled) {
            settings.numberRowEnabled = it
            layoutChanged()
        })
        layout.addView(toggleRow("Number pad", "Open for numeric fields", settings.numericPadEnabled) {
            settings.numericPadEnabled = it
            layoutChanged()
        })
        layout.addView(toggleRow("Compact keys", "", settings.compactKeys) {
            settings.compactKeys = it
            layoutChanged()
        })
        layout.addView(sizeControl("Key spacing", settings.spacing, 2, 8, 1, "dp") {
            settings.spacing = it
            layoutChanged()
        })
        val curve = sizeControl("Corner radius", settings.curve, 0, 22, 1, "dp") {
            settings.curve = it
            layoutChanged()
        }
        curve.visibility = if (settings.roundedKeys) View.VISIBLE else View.GONE
        layout.addView(toggleRow("Rounded keys", "", settings.roundedKeys) {
            settings.roundedKeys = it
            curve.visibility = if (it) View.VISIBLE else View.GONE
            layoutChanged()
        })
        layout.addView(curve)
        val card = section("Typing")
        card.addView(toggleRow("Adapt to apps", "Casual chat, formatted mail, lists in notes and literal code", settings.appAware) {
            settings.appAware = it
        })
        card.addView(appText("Type alongside English", 16f, colors.text).apply { setPadding(0, dp(12), 0, dp(8)) })
        card.addView(choiceRow(listOf("Off", "ES", "FR", "DE", "PT"), settings.language) {
            settings.language = it
        })
        card.addView(appText("Spanish, French, German or Brazilian Portuguese", 13f, colors.muted).apply { setPadding(0, dp(6), 0, dp(10)) })
        card.addView(toggleRow("Suggestions", "Show words above the keys", settings.suggestionsEnabled) {
            settings.suggestionsEnabled = it
            refreshPreview()
        })
        val strength = choiceRow(listOf("Gentle", "Balanced", "Strong"), settings.correctionLevel) {
            settings.correctionLevel = it
        }
        strength.visibility = if (settings.autocorrectEnabled) View.VISIBLE else View.GONE
        card.addView(toggleRow("Autocorrect", "Backspace once to undo a correction", settings.autocorrectEnabled) {
            settings.autocorrectEnabled = it
            strength.visibility = if (it) View.VISIBLE else View.GONE
        })
        card.addView(strength)
        card.addView(toggleRow("Expand shortcuts", "Let autocorrect expand idk, btw and omw", settings.expandShortcuts) {
            settings.expandShortcuts = it
        })
        card.addView(toggleRow("Auto-capitalize", "Start sentences with a capital", settings.autoCapitalizeEnabled) {
            settings.autoCapitalizeEnabled = it
        })
        card.addView(toggleRow("Smart punctuation", "Use curly double quotes", settings.smartPunctuation) {
            settings.smartPunctuation = it
        })
        card.addView(toggleRow("Adaptive touch", "Adapt to where your fingers land", settings.adaptiveTouch) {
            settings.adaptiveTouch = it
        })
        card.addView(toggleRow("Glide typing", "Swipe through letters to spell English words", settings.glideTyping) {
            settings.glideTyping = it
        })
        val learning = section("Personalisation")
        learning.addView(toggleRow("Remember key positions",
            "Keep average tap offsets for each layout on this device", settings.rememberTouch) {
            settings.rememberTouch = it
            ParakeyImeService.instance?.applyAppearance()
        })
        learning.addView(toggleRow("Learn words and phrases",
            "Remember frequent phrases of up to three words and corrections you undo. Stored on this device.", settings.learnPhrases) {
            settings.learnPhrases = it
        })
        learning.addView(appText("Reset learning", 14f, colors.accent, true).apply {
            minimumHeight = dp(48)
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Reset learning?")
                    .setMessage("Forget tap offsets, learned phrases and correction preferences. Your personal dictionary will stay.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Reset") { _, _ ->
                        ParakeyImeService.instance?.resetLearning() ?: run {
                            TypingMemory(context).clear()
                            com.parakey.keyboard.keyboard.TouchProfile(context).reset()
                        }
                        Toast.makeText(context, "Learning reset", Toast.LENGTH_SHORT).show()
                    }.show()
            }
        })
        val personalRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val personalText = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        personalText.addView(appText("Personal dictionary", 16f, colors.text))
        personalCount = appText("", 13f, colors.muted).apply { setPadding(0, dp(2), 0, 0) }
        personalText.addView(personalCount)
        personalRow.addView(personalText, LinearLayout.LayoutParams(0, -2, 1f))
        val addWord = appText("Add word", 12f, colors.accent, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setRoundedBackground(colorWithAlpha(colors.accent, 20), 10f)
            setOnClickListener { showAddWordDialog() }
        }
        personalRow.setOnClickListener {
            val words = settings.personalWords.sorted()
            if (words.isEmpty()) showAddWordDialog()
            else AlertDialog.Builder(this)
                .setTitle("Personal dictionary")
                .setItems(words.toTypedArray()) { _, index ->
                    val word = words[index]
                    AlertDialog.Builder(this)
                        .setTitle(word)
                        .setMessage(settings.voiceAliases.entries.firstOrNull { it.value == word }?.let {
                            "Recognised in dictation as “" + it.key + "”"
                        } ?: "This word is protected from autocorrect.")
                        .setPositiveButton("Keep", null)
                        .setNegativeButton("Remove") { _, _ ->
                            settings.removePersonalWord(word)
                            refreshSetup()
                        }.show()
                }.show()
        }
        personalRow.addView(addWord)
        learning.addView(personalRow)

        val feedback = section("Key feedback")
        fun updateFeel() = ParakeyImeService.instance?.applyAppearance()
        feedback.addView(toggleRow("Key previews", "Show the letter as you press it", settings.keyPreviews) {
            settings.keyPreviews = it
            updateFeel()
        })
        val vibration = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(sizeControl("Strength", settings.hapticPower, 5, 100) {
                settings.hapticPower = it
                updateFeel()
            })
            addView(sizeControl("Duration", settings.hapticLength, 5, 40, unit = "ms") {
                settings.hapticLength = it
                updateFeel()
            })
        }
        val custom = toggleRow("Custom vibration", "Strength depends on your phone", settings.customHaptics) {
            settings.customHaptics = it
            vibration.visibility = if (it) View.VISIBLE else View.GONE
            updateFeel()
        }
        fun showHaptics() {
            custom.visibility = if (settings.hapticsEnabled) View.VISIBLE else View.GONE
            vibration.visibility = if (settings.hapticsEnabled && settings.customHaptics) View.VISIBLE else View.GONE
        }
        feedback.addView(toggleRow("Haptic feedback", "", settings.hapticsEnabled) {
            settings.hapticsEnabled = it
            showHaptics()
            updateFeel()
        })
        showHaptics()
        feedback.addView(custom)
        feedback.addView(vibration)
        feedback.addView(toggleRow("Key sounds", "", settings.soundEnabled) {
            settings.soundEnabled = it
            updateFeel()
        })
        feedback.addView(sizeControl("Long press", settings.holdDelay, 200, 650, 25, "ms") {
            settings.holdDelay = it
            updateFeel()
        })
        feedback.addView(sizeControl("Spacebar travel per character", settings.cursorStep, 8, 24, 2, "dp") {
            settings.cursorStep = it
            updateFeel()
        })

        val voice = section("Dictation")
        voice.addView(toggleRow("Stop after silence", "Finish after 1.6 seconds of quiet following speech", settings.silenceStop) {
            settings.silenceStop = it
        })
        voice.addView(toggleRow("Grammar fixes", "Fix common verb forms in English dictation", settings.grammar) {
            settings.grammar = it
        })
        voice.addView(toggleRow("Spoken punctuation", "Say “comma”, “question mark” or “new line”",
            settings.spokenPunctuation) { settings.spokenPunctuation = it })
        voice.addView(toggleRow("Remove fillers", "Skip hesitations like “um” and “uh”",
            settings.cleanFillers) { settings.cleanFillers = it })
        voice.addView(toggleRow("Format speech", "Add punctuation, group sentences and restore technical names",
            settings.formatVoice) { settings.formatVoice = it })
        voice.addView(toggleRow("Voice commands", "Say just “delete last word”, “new line” or “new paragraph”, then tap stop",
            settings.voiceEdits) { settings.voiceEdits = it })
        section("Clipboard").addView(toggleRow("Recent clips",
            "Keep pasted clips for one hour. Turning this off clears saved clips.", settings.keepClips) {
            settings.keepClips = it
        })
    }

    private fun showAddWordDialog() {
        fun field(label: String) = EditText(this).apply {
            hint = label
            setHintTextColor(colors.muted)
            setTextColor(colors.text)
            textSize = 16f
            isSingleLine = true
            filters = arrayOf(android.text.InputFilter.LengthFilter(64))
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setRoundedBackground(colors.background, 12f)
        }
        val input = field("Name or word")
        val spoken = field("Heard as in dictation (optional)")
        val fields = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(16), dp(22), 0)
            addView(input)
            addView(spoken, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Add to personal dictionary")
            .setView(fields)
            .setPositiveButton("Add", null)
            .setNegativeButton("Cancel", null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val word = input.text.toString().trim()
            if (word.length < 2) {
                input.error = "Enter at least two characters"
            } else {
                settings.addPersonalWord(word, spoken.text.toString())
                refreshSetup()
                dialog.dismiss()
            }
        }
    }

    private fun buildThemeCard(): View {
        val card = group()
        preview = KeyboardView(this).apply {
            id = R.id.keyboard_preview
            isEnabled = false
            isClickable = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        refreshPreview()
        val frame = object : FrameLayout(this) {
            // Software canvases ignore clipToOutline.
            override fun dispatchDraw(canvas: android.graphics.Canvas) {
                if (canvas.isHardwareAccelerated) return super.dispatchDraw(canvas)
                val radius = dp(14).toFloat()
                canvas.save()
                canvas.clipPath(android.graphics.Path().apply {
                    addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, android.graphics.Path.Direction.CW)
                })
                super.dispatchDraw(canvas)
                canvas.restore()
            }
        }.apply {
            setRoundedBackground(colors.background, 14f)
            clipToOutline = true
            contentDescription = "Try this keyboard in the test pad"
            setOnClickListener { openTestPad() }
            addView(preview, FrameLayout.LayoutParams(-1, -2))
        }
        card.addView(frame, LinearLayout.LayoutParams(-1, -2).apply {
            topMargin = dp(9)
            bottomMargin = dp(12)
        })
        val modes = listOf(
            "system" to "System",
            "light" to "Light",
            "dark" to "Dark",
            "amoled" to "AMOLED",
        )
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        row.setRoundedBackground(colors.background, 16f)
        row.setPadding(dp(3), dp(3), dp(3), dp(3))
        for ((value, label) in modes) {
            val selected = settings.theme == value
            val button = appText(label, 13f, if (selected) colors.text else colors.muted, selected).apply {
                gravity = Gravity.CENTER
                minimumHeight = dp(44)
                isSelected = selected
                setRoundedBackground(if (selected) colors.card else Color.TRANSPARENT, 13f,
                    colorWithAlpha(colors.accent, 30))
                setOnClickListener {
                    if (!selected) {
                        settings.theme = value
                        ParakeyImeService.instance?.applyAppearance()
                        recreate()
                    }
                }
            }
            row.addView(button, LinearLayout.LayoutParams(0, -1, 1f))
        }
        card.addView(row)
        val accents = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        for (name in KeyboardTheme.accents) {
            val accent = KeyboardTheme.accentPalette(name, night)
            val selected = settings.accent == name
            val swatch = FrameLayout(this).apply {
                contentDescription = name.replaceFirstChar { it.uppercase() }
                isSelected = selected
                setOnClickListener {
                    if (!selected) {
                        settings.accent = name
                        ParakeyImeService.instance?.applyAppearance()
                        recreate()
                    }
                }
            }
            val dot = appText(if (selected) "✓" else "", 19f, colors.onAccent, true).apply {
                gravity = Gravity.CENTER
                setRoundedBackground(accent.color, 18f)
            }
            swatch.addView(dot, FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER))
            accents.addView(swatch, LinearLayout.LayoutParams(0, dp(58), 1f))
        }
        card.addView(accents)
        return card
    }

    private fun refreshPreview() {
        preview.applyStyle(settings, landscape = true)
        preview.setSuggestions(if (settings.suggestionsEnabled) listOf("I", "the", "you") else emptyList())
    }

    private fun buildUpdateCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            background = roundedDrawable(this@MainActivity, colors.card, 20f)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
        }
        card.addView(appText("Parakey ${BuildConfig.VERSION_NAME}", 16f, colors.text, bold = true))
        updateStatus = appText("Check for a newer version of Parakey.", 12f, colors.muted).apply {
            setPadding(0, dp(4), 0, dp(10))
        }
        card.addView(updateStatus)

        card.addView(toggleRow("Check daily", "", settings.autoUpdateCheck) {
            settings.autoUpdateCheck = it
            if (it) checkForUpdates(silent = true)
        })
        card.addView(toggleRow("Auto-download updates", "Android asks before installing", settings.autoUpdateDownload) {
            settings.autoUpdateDownload = it
        })

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        updateAction = appText("Check now", 12.5f, colors.onAccent, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setRoundedBackground(colors.accent, 12f, rippleColor = colorWithAlpha(colors.onAccent, 35))
            setOnClickListener { onUpdateAction() }
        }
        actions.addView(updateAction, LinearLayout.LayoutParams(-2, -2))
        val releases = appText("Release notes", 12f, colors.accent, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(4), dp(10))
            setOnClickListener { openUrl("${BuildConfig.PROJECT_URL}/releases") }
        }
        actions.addView(releases, LinearLayout.LayoutParams(-2, -2))
        card.addView(actions)
        return card
    }

    private fun onUpdateAction() {
        val info = availableUpdate
        if (downloadingUpdate) return
        if (info == null) {
            checkForUpdates(silent = false)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Install Parakey ${info.version}?")
            .setMessage(
                buildString {
                    append('\n')
                    if (info.notes.isNotBlank()) {
                        append(info.notes)
                        append('\n')
                    }
                    append("\nThe APK is checked against the release SHA-256 before Android asks you to install it. Your settings and speech model are kept.")
                },
            )
            .setPositiveButton("Download and install") { _, _ -> downloadUpdate(info) }
            .setNegativeButton("Later") { _, _ ->
                settings.dismissedUpdateVersion = info.version
                updateStatus?.text = "Parakey ${info.version} is available — check again anytime."
            }
            .show()
    }

    private fun checkForUpdates(silent: Boolean) {
        if (checkingUpdate) return
        checkingUpdate = true
        updateStatus?.text = "Checking for updates…"
        Thread({
            val result = updateChecker.check()
            runOnUiThread {
                checkingUpdate = false
                result.onSuccess { info ->
                    settings.lastUpdateCheck = System.currentTimeMillis()
                    availableUpdate = info
                    if (info == null) {
                        updateStatus?.text = "Parakey ${BuildConfig.VERSION_NAME} is up to date."
                        updateAction?.text = "Check now"
                    } else {
                        updateStatus?.text = "Parakey ${info.version} is available. " +
                            if (info.notes.isNotBlank()) info.notes else ""
                        updateAction?.text = "Update to ${info.version}"
                        if (settings.autoUpdateDownload && !downloadingUpdate) {
                            downloadUpdate(info)
                        }
                    }
                }.onFailure { error ->
                    availableUpdate = null
                    updateStatus?.text = if (silent) {
                        "Could not check for updates. Check your connection."
                    } else {
                        "Update check failed: ${error.message}"
                    }
                    updateAction?.text = "Try again"
                }
            }
        }, "parakey-update-check").start()
    }

    private fun downloadUpdate(info: UpdateInfo) {
        downloadingUpdate = true
        updateStatus?.text = "Downloading Parakey ${info.version}…"
        updateAction?.text = "Downloading…"
        updateDownloader.download(info, object : UpdateDownloader.Listener {
            override fun onProgress(percent: Int, downloadedBytes: Long, totalBytes: Long) {
                runOnUiThread {
                    updateStatus?.text = "Downloading Parakey ${info.version}… $percent%"
                }
            }

            override fun onReady(file: File) {
                runOnUiThread {
                    downloadingUpdate = false
                    updateStatus?.text = "Verified. Android will ask you to install."
                    updateAction?.text = "Install ${info.version}"
                    installApk(file)
                }
            }

            override fun onError(message: String) {
                runOnUiThread {
                    downloadingUpdate = false
                    updateStatus?.text = "Update download failed: $message"
                    updateAction?.text = "Try again"
                }
            }
        }.let { it })
    }

    private fun installApk(file: File) {
        if (Build.VERSION.SDK_INT >= 26 && !packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(this)
                .setTitle("Allow installs from Parakey")
                .setMessage(
                    "Android needs permission to install the downloaded update. Turn on " +
                        "\"Allow from this source\" for Parakey, then tap Install again.",
                )
                .setPositiveButton("Open settings") { _, _ ->
                    try {
                        startActivity(
                            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                                .setData(Uri.parse("package:$packageName")),
                        )
                    } catch (_: Throwable) {
                        Toast.makeText(this, "Open Settings → Apps → Parakey", Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(
                    UpdateFileProvider.uriFor(this@MainActivity, file),
                    "application/vnd.android.package-archive",
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (t: Throwable) {
            Toast.makeText(this, "Could not open the installer: ${t.message}", Toast.LENGTH_LONG).show()
            openUrl(BuildConfig.PROJECT_URL + "/releases")
        }
    }

    private fun buildFooter(): View {
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, dp(4))
        }
        footer.addView(appText("Parakey ${BuildConfig.VERSION_NAME} · On-device speech", 10.5f, colors.muted))
        footer.addView(appText(
            "NVIDIA Parakeet TDT-CTC 110M (CC-BY-4.0) · sherpa-onnx",
            10f,
            colors.muted,
        ).apply { setPadding(0, dp(4), 0, 0) })
        val links = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        links.addView(link("Project on GitHub") { openUrl(BuildConfig.PROJECT_URL) })
        links.addView(appText("  ·  ", 10f, colors.muted))
        links.addView(link("Model license") { openUrl("https://creativecommons.org/licenses/by/4.0/") })
        footer.addView(links)
        return footer
    }

    private fun link(text: String, action: () -> Unit): TextView =
        appText(text, 10.5f, colors.accent, bold = true).apply {
            setOnClickListener { action() }
            isClickable = true
        }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Throwable) {
            Toast.makeText(this, "No browser available", Toast.LENGTH_SHORT).show()
        }
    }

    private fun appText(text: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            setTextColor(color)
            textSize = sizeSp
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            includeFontPadding = false
        }

    private fun refreshSetup() {
        if (!::stepEnable.isInitialized) return
        val component = ComponentName(this, ParakeyImeService::class.java)
        val inputMethodManager = getSystemService(InputMethodManager::class.java)
        val isEnabled = inputMethodManager
            ?.enabledInputMethodList
            ?.any {
                it.packageName == component.packageName &&
                    (it.serviceName == component.className || it.serviceName == component.flattenToShortString())
            }
            ?: false
        // Android 14+ no longer lets target-35 apps read the default IME secure
        // setting. A live service instance is a reliable proxy: the system binds
        // the IME service once it is selected or used.
        val isSelected = isEnabled && ParakeyImeService.instance != null
        when {
            isSelected -> setPill(stepEnable.status, "SELECTED", colors.accent)
            isEnabled -> setPill(stepEnable.status, "ENABLED", colors.warning)
            else -> setPill(stepEnable.status, "NOT ENABLED", colors.danger)
        }
        stepEnable.primary.text = if (isSelected) "Keyboard settings" else "Enable keyboard"

        val modelReady = repository.isInstalled()
        if (modelReady && isEnabled && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            ParakeetEngine.get(this).preload()
        }
        if (downloading) {
            setPill(stepModel.status, "DOWNLOADING", colors.warning)
        } else if (modelReady) {
            setPill(stepModel.status, "READY", colors.accent)
        } else {
            setPill(stepModel.status, "NEEDED", colors.warning)
        }
        stepModel.primary.text = if (modelReady) "Model ready ✓" else "Download model"
        stepModel.primary.isEnabled = !downloading
        stepModel.secondary?.visibility = if (modelReady) View.VISIBLE else View.GONE
        if (!downloading && !modelReady) {
            stepModel.note?.text = if (BuildConfig.MODEL_URL.isBlank()) {
                "Dev build: push the model with scripts/push-model.sh"
            } else {
                "One-time 126 MB download · CC-BY-4.0 · works offline"
            }
        } else if (modelReady) {
            stepModel.note?.text = "Ready on this device · ${repository.installedBytes() / (1024 * 1024)} MB · offline"
        }

        val micGranted = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        setPill(stepMic.status, if (micGranted) "GRANTED" else "NEEDED", if (micGranted) colors.accent else colors.warning)
        stepMic.primary.text = if (micGranted) "Microphone allowed ✓" else "Allow microphone"

        personalCount?.text = buildString {
            append("${settings.personalWords.size} word")
            if (settings.personalWords.size != 1) append("s")
            append(" · never autocorrected")
        }
        setupTitle.text = when {
            !isEnabled -> "Enable Parakey"
            !isSelected -> "Choose Parakey"
            else -> "Keyboard setup"
        }
        setupSummary.text = when {
            downloading -> "Downloading speech model…"
            !isEnabled -> "Set up typing and offline dictation"
            !isSelected -> "Enabled · Select as your keyboard"
            !modelReady -> "Typing ready · Add offline dictation"
            !micGranted -> "Allow microphone access to dictate"
            else -> "Typing and offline dictation ready"
        }
        if (!isSelected) {
            tryField.hint = "Enable Parakey, then tap here to try it…"
        } else {
            tryField.hint = "Type here, or dictate with your voice…"
        }
    }

    private fun setPill(view: TextView, text: String, color: Int) {
        view.text = text
        view.setTextColor(color)
        view.background = roundedDrawable(this, colorWithAlpha(color, 24), 50f)
    }

    private fun onModelAction() {
        if (repository.isInstalled()) {
            Toast.makeText(this, "The Parakeet model is ready.", Toast.LENGTH_SHORT).show()
            ParakeetEngine.get(this).preload()
            return
        }
        if (downloading) return
        if (BuildConfig.MODEL_URL.isBlank() || BuildConfig.TOKENS_URL.isBlank()) {
            AlertDialog.Builder(this)
                .setTitle("Model URL not set")
                .setMessage(
                    "This development build does not have a hosted model URL.\n\n" +
                        "Push the model with scripts/push-model.sh, or rebuild with " +
                        "-PmodelUrl=… -PtokensUrl=… pointing at the release assets.",
                )
                .setPositiveButton("OK", null)
                .show()
            return
        }
        startDownload()
    }

    private fun startDownload() {
        downloading = true
        refreshSetup()
        stepModel.progress?.visibility = View.VISIBLE
        stepModel.progress?.progress = 0
        stepModel.note?.text = "Downloading… 0%"
        stepModel.primary.text = "Downloading…"
        stepModel.primary.isEnabled = false
        setPill(stepModel.status, "DOWNLOADING", colors.warning)
        downloader = ModelDownloader(this)
        downloader.start(object : ModelDownloader.Listener {
            override fun onProgress(percent: Int, downloadedBytes: Long, totalBytes: Long) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    downloading = true
                    stepModel.progress?.progress = percent
                    stepModel.note?.text = "Downloading… $percent% · ${downloadedBytes / (1024 * 1024)} / ${totalBytes / (1024 * 1024)} MB"
                    setPill(stepModel.status, "DOWNLOADING", colors.warning)
                }
            }

            override fun onComplete() {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    downloading = false
                    stepModel.progress?.visibility = View.GONE
                    stepModel.primary.isEnabled = true
                    stepModel.primary.text = "Model ready ✓"
                    Toast.makeText(this@MainActivity, "Speech model installed.", Toast.LENGTH_SHORT).show()
                    ParakeetEngine.get(this@MainActivity).preload()
                    refreshSetup()
                }
            }

            override fun onError(message: String) {
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    downloading = false
                    stepModel.progress?.visibility = View.GONE
                    stepModel.primary.isEnabled = true
                    stepModel.primary.text = "Download model"
                    refreshSetup()
                    stepModel.note?.text = "Download failed: $message"
                    setPill(stepModel.status, "FAILED", colors.danger)
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Download failed")
                        .setMessage(message)
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        })
    }

    private fun reinstallModel() {
        if (downloading) return
        AlertDialog.Builder(this)
            .setTitle("Re-download the model?")
            .setMessage("This removes the 126 MB model from this device and downloads it again.")
            .setPositiveButton("Re-download") { _, _ ->
                repository.reset()
                startDownload()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun onMicrophoneAction() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "The microphone is already allowed.", Toast.LENGTH_SHORT).show()
            return
        }
        if (Build.VERSION.SDK_INT >= 23 && shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            AlertDialog.Builder(this)
                .setTitle("Microphone access")
                .setMessage("Parakey needs the microphone only while you dictate. Audio is transcribed on this phone.")
                .setPositiveButton("Continue") { _, _ ->
                    requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
                }
                .setNegativeButton("Not now", null)
                .show()
        } else {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MIC)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_MIC) {
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            Toast.makeText(
                this,
                if (granted) "Microphone allowed" else "Microphone permission is needed for dictation",
                Toast.LENGTH_SHORT,
            ).show()
            refreshSetup()
        }
    }

    private fun openKeyboardSettings() {
        try {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
            Toast.makeText(this, "Turn on Parakey, then come back.", Toast.LENGTH_LONG).show()
        } catch (_: Throwable) {
            Toast.makeText(this, "Could not open keyboard settings", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showKeyboardPicker() {
        val imm = getSystemService(InputMethodManager::class.java)
        imm?.showInputMethodPicker()
    }

    companion object {
        private const val REQUEST_MIC = 7101
    }
}
