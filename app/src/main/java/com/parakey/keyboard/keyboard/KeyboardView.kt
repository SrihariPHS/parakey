package com.parakey.keyboard.keyboard

import android.content.Context
import com.parakey.keyboard.R
import com.parakey.keyboard.SettingsStore
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.parakey.keyboard.text.Glide
import com.parakey.keyboard.text.SuggestionEngine
import com.parakey.keyboard.ui.colorWithAlpha
import com.parakey.keyboard.ui.dp
import com.parakey.keyboard.ui.sp
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

class KeyboardView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private companion object {
        const val RELEASE_MS = 150f
        const val BUBBLE_HOLD_MS = 35L
        const val BUBBLE_FADE_MS = 110f
        const val AMPLITUDE_MS = 50f
    }

    interface Listener {
        fun onGlide(word: String)
        fun onText(text: String)
        fun onBackspace()
        fun onEnter()
        fun onSpace()
        fun onMic()
        fun onSettings()
        fun onUndo()
        fun onCancelDictation()
        fun onClipboardRequest()
        fun onClipboardPaste()
        fun onClipboardItem(text: String)
        fun onClipboardClose()
        fun onSuggestion(text: String)
        fun onAlternate(text: String)
        fun onCursorMove(direction: Int)
        fun onDeleteWord()
    }

    var listener: Listener? = null
    var palette: KeyboardPalette = KeyboardTheme.palette(context)
        private set
    var dimens: KeyboardDimens = KeyboardDimens()
        private set

    private var page = KeyboardPage.LETTERS
    private var shift = ShiftState.OFF
    private var micEnabled = true
    private var recording = false
    private var processing = false
    private var voiceMode = false
    private var statusText = "Tap the mic and speak"
    private var undoAvailable = false
    private var bottomInset = 0
    private var search: PanelSearch? = null
    private var clipboardMode = false
    private var clipboardItems: List<String> = emptyList()
    private var clipboardPreview = ""
    private var sensitiveClip = false
    private var clipScroll = 0f
    private var maxClipScroll = 0f
    private var clipDownY = 0f
    private var initialScroll = 0f
    private var clipboardDown: String? = null
    private val touchSlop = android.view.ViewConfiguration.get(context).scaledTouchSlop
    // The keys only move when the keyboard's size, page or style does. The strip above them changes as you type.
    private var geometryDirty = true
    private var stripDirty = true
    private var suggestions: List<String> = emptyList()
    private val profile = TouchProfile(context)
    private val offsetX get() = profile.x
    private val offsetY get() = profile.y
    private val traceWord = com.parakey.keyboard.text.TouchWord()

    fun finishTyping() {
        closeSearch()
        traceWord.clear()
        lastTap = 0L
        rapid = false
        profile.flush()
    }

    fun resetCalibration() {
        traceWord.clear()
        profile.reset()
    }

    fun touchSuggestion(word: String) = if (adaptive && !privateField)
        traceWord.suggest(word, glidePredictions, glideVocabulary) else null

    var glideVocabulary: Set<String> = emptySet()
    var glidePredictions: List<String> = emptyList()
    var glideEnabled = false
    var showAlternatives = true
    private val trace = ArrayList<Glide.Point>()
    private var glideStart: Char? = null
    private var gliding = false
    private var adaptive = false
    private var likelyLetters = emptySet<Char>()
    private var numberRow = false
    private var numericOnly = false
    private var numberDecimal = false
    private var phone = false
    private var shortcut = ","
    private var enterLabel = ""
    private var privateField = false
    private var numberSigned = false
    private var emojiRecents: List<String> = emptyList()
    private var hapticsEnabled = true
    private var soundEnabled = true
    private var hapticEvents = 0
    private val suggestionRects = mutableListOf<RectF>()

    private val amplitudes = FloatArray(64)
    private var amplitudeIndex = 0
    private var amplitudeAt = 0L
    private var loudness = 0f
    private var stripChangedAt = 0L

    private var keyRects: List<Pair<Key, RectF>> = emptyList()
    private var keyTouchRects: List<Pair<Key, RectF>> = emptyList()
    private val keyById = mutableMapOf<String, RectF>()
    private val secondaryPresses = mutableMapOf<Int, Pair<Key, RectF>>()
    private var pressedSuggestionText: String? = null
    private var pressedSuggestionRect: RectF? = null
    private var lastShiftTapTime = 0L
    private var micRect = RectF()
    private var gearRect = RectF()
    private var clipRect = RectF()
    private var suggestionRect = RectF()
    private var undoRect = RectF()
    private var cancelRect = RectF()
    private val clipboardRects = LinkedHashMap<String, RectF>()

    private var pressedKey: Key? = null
    private var pressedRect: RectF? = null
    private var longPressRunnable: Runnable? = null
    private var alternatePopup: List<String>? = null
    private var alternateSelected = -1
    private var alternateKey: Key? = null
    private val popupCells = mutableListOf<RectF>()
    private val popupBounds = RectF()
    private var cursorMode = false
    private var cursorAnchorX = 0f
    private var backspaceWordDeleted = false
    private var pressStartedOnBackspace = false
    private var lastDownX = 0f
    private var lastDownY = 0f
    private var pressedTopBar: String? = null
    private var activePointerId = -1
    private var pressedPointerId = -1
    private var longPressFired = false
    private val handler = Handler(Looper.getMainLooper())

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    private var repeatCount = 0
    private var holdDelay = 400L
    private var cursorStep = 16
    private var previews = true
    private var vibration: android.os.VibrationEffect? = null
    private val vibrator by lazy { context.getSystemService(android.os.Vibrator::class.java) }
    private val repeatRunnable = object : Runnable {
        override fun run() {
            if (pressedKey?.action == KeyAction.BACKSPACE) {
                listener?.onBackspace()
                repeatCount++
                handler.postDelayed(this, when {
                    repeatCount < 5 -> 100L
                    repeatCount < 16 -> 65L
                    else -> 40L
                })
            }
        }
    }

    init {
        isClickable = true
        // The IME window must not take focus from the editor: doing so clears
        // the text selection and breaks Select-all + Copy.
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        contentDescription = "Parakey keyboard"
        setWillNotDraw(false)
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
    }

    private var widthPercent = 100
    private var split = false
    private var lastTap = 0L
    private var rapid = false
    private var alignment = 0
    private var keyAreaWidth = 0f

    fun applyStyle(settings: SettingsStore, landscape: Boolean) {
        profile.configure(settings, landscape)
        holdDelay = settings.holdDelay.toLong()
        previews = settings.keyPreviews
        cursorStep = settings.cursorStep
        vibration = if (settings.customHaptics && settings.hapticsEnabled && isEnabled)
            android.os.VibrationEffect.createOneShot(settings.hapticLength.toLong(), settings.hapticPower * 255 / 100)
        else null
        val nextSplit = settings.layoutMode == 1
        val nextWidth = if (settings.layoutMode == 2 || nextSplit) 100 else settings.widthPercent
        if (split != nextSplit || widthPercent != nextWidth || alignment != settings.alignment) {
            split = nextSplit
            widthPercent = nextWidth
            alignment = settings.alignment
            geometryDirty = true
            requestLayout()
            invalidate()
        }
        setPalette(KeyboardTheme.palette(context, settings.theme, settings.accent))
        val compact = settings.compactKeys
        setDimens(KeyboardDimens(
            row = (if (landscape) (if (compact) 34f else 40f) else (if (compact) 42f else 50f)) *
                settings.heightPercent / 100f,
            topBar = if (landscape) 40f else 50f,
            gap = (settings.spacing - if (landscape) 1 else 0).coerceAtLeast(1).toFloat(),
            letterSize = if (landscape) 18f else 22f,
            rowGap = if (landscape) 0f else 2.5f,
            specialSize = if (landscape) 12f else 14f,
            keyRadius = if (settings.roundedKeys) settings.curve.toFloat() else 4f,
        ))
        setNumberRow(settings.numberRowEnabled)
    }

    fun setPalette(next: KeyboardPalette) {
        if (palette == next) return
        palette = next
        keysChanged()
    }

    fun setEmojiRecents(next: List<String>) {
        if (emojiRecents == next) return
        emojiRecents = next.take(8)
        if (page == KeyboardPage.EMOJI) {
            geometryDirty = true
            requestLayout()
            invalidate()
        }
    }

    fun setNumericOnly(enabled: Boolean) {
        if (numericOnly == enabled) return
        numericOnly = enabled
        if (enabled) {
            setPage(KeyboardPage.NUMBER)
        } else if (page == KeyboardPage.NUMBER) {
            setPage(KeyboardPage.LETTERS)
        }
    }

    fun isNumericOnly(): Boolean = numericOnly

    fun setEditor(phone: Boolean, shortcut: String, enterLabel: String, privateField: Boolean) {
        if (this.phone == phone && this.shortcut == shortcut && this.enterLabel == enterLabel &&
            this.privateField == privateField && !privateField) return
        this.phone = phone
        this.shortcut = shortcut
        this.enterLabel = enterLabel
        if (privateField) {
            closeSearch()
            if (page == KeyboardPage.EMOJI) setPage(KeyboardPage.LETTERS)
            forgetPresses()
        }
        this.privateField = privateField
        geometryDirty = true
        requestLayout()
        invalidate()
    }

    fun setNumberPadOptions(decimal: Boolean, signed: Boolean) {
        if (numberDecimal == decimal && numberSigned == signed) return
        numberDecimal = decimal
        numberSigned = signed
        if (page == KeyboardPage.NUMBER) {
            geometryDirty = true
            requestLayout()
            invalidate()
        }
    }

    fun setNumberRow(enabled: Boolean) {
        if (numberRow == enabled) return
        numberRow = enabled
        clearModalGesture()
        geometryDirty = true
        requestLayout()
        invalidate()
    }

    fun setFeedback(haptics: Boolean, sound: Boolean) {
        hapticsEnabled = haptics
        soundEnabled = sound
    }

    fun resetFeedbackCounters() {
        hapticEvents = 0
        KeySound.played.set(0)
    }

    fun feedbackCounters(): Pair<Int, Int> = hapticEvents to KeySound.played.get()

    fun setDimens(next: KeyboardDimens) {
        if (dimens == next) return
        dimens = next
        geometryDirty = true
        requestLayout()
        invalidate()
    }

    fun setBottomInset(px: Int) {
        if (bottomInset != px) {
            bottomInset = px
            geometryDirty = true
            requestLayout()
            invalidate()
        }
    }

    fun setPage(next: KeyboardPage) {
        if (page == next) return
        page = next
        clearModalGesture()
        pressedKey = null
        secondaryPresses.clear()
        geometryDirty = true
        requestLayout()
        invalidate()
    }

    fun currentPage(): KeyboardPage = page

    fun setShiftState(next: ShiftState) {
        if (next == ShiftState.OFF) lastShiftTapTime = 0L
        if (shift == next) return
        shift = next
        keysChanged()
    }

    fun shiftState(): ShiftState = shift

    fun setMicEnabled(enabled: Boolean, reason: String? = null) {
        micEnabled = enabled
        if (!enabled) {
            statusText = reason ?: "Voice typing is off in password fields"
            if (voiceMode) {
                hideVoiceMode()
            }
        }
        invalidate()
    }

    fun setStatus(text: String) {
        if (statusText == text) return
        statusText = text
        invalidate()
    }

    fun setRecording(value: Boolean) {
        recording = value
        processing = false
        if (value) {
            for (i in amplitudes.indices) amplitudes[i] = 0f
        }
        invalidate()
    }

    fun setProcessing(value: Boolean) {
        processing = value
        recording = false
        invalidate()
    }

    fun showVoiceMode() {
        closeSearch()
        voiceMode = true
        clipboardMode = false
        loudness = 0f
        stripDirty = true
        stripChangedAt = SystemClock.uptimeMillis()
        recording = false
        processing = false
        statusText = "Preparing model…"
        invalidate()
    }

    fun hideVoiceMode() {
        if (!voiceMode && !recording && !processing) return
        if (voiceMode) stripChangedAt = SystemClock.uptimeMillis()
        voiceMode = false
        stripDirty = true
        recording = false
        processing = false
        invalidate()
    }

    fun isVoiceMode(): Boolean = voiceMode

    private var swipeChoices = false
    fun hasSwipeChoices() = swipeChoices
    fun showUndo(available: Boolean) {
        if (!swipeChoices && undoAvailable == available) return
        swipeChoices = false
        undoAvailable = available
        stripChanged()
    }

    private fun stripChanged() {
        stripDirty = true
        invalidate()
    }

    /** The resting picture of the keys is out of date. */
    private fun keysChanged() {
        facesDirty = true
        invalidate()
    }

    fun addAmplitude(level: Float) {
        amplitudes[amplitudeIndex] = level.coerceIn(0f, 1f)
        amplitudeIndex = (amplitudeIndex + 1) % amplitudes.size
        amplitudeAt = SystemClock.uptimeMillis()
        if (recording) postInvalidateOnAnimation()
    }

    fun getStatus(): String = statusText

    fun setTypingContext(enabled: Boolean, prefix: String, candidates: List<String>) {
        adaptive = enabled && !privateField && !numericOnly
        if (!adaptive || prefix.isEmpty()) traceWord.clear()
        likelyLetters = if (!adaptive || prefix.isEmpty()) emptySet() else candidates
            .filter { it.startsWith(prefix, ignoreCase = true) }
            .mapNotNull { it.getOrNull(prefix.length)?.lowercaseChar() }.toSet()
    }

    fun setSuggestions(items: List<String>) {
        if (swipeChoices && undoAvailable && showAlternatives && !privateField && !numericOnly) return
        if (suggestions == items) return
        if (pressedTopBar == "suggestion") {
            pressedTopBar = null
            pressedSuggestionText = null
            pressedSuggestionRect = null
        }
        suggestions = items
        stripChanged()
    }

    fun setClipboardData(items: List<String>, preview: String, sensitive: Boolean = false) {
        if (items == clipboardItems && preview == clipboardPreview && sensitive == sensitiveClip) return
        clipboardDown = null
        sensitiveClip = sensitive
        clipboardItems = items
        search?.update(items)
        clipboardPreview = preview
        clipScroll = 0f
        stripDirty = true
        if (clipboardMode) invalidate()
    }

    fun showClipboardMode() {
        clipScroll = 0f
        clipboardMode = true
        voiceMode = false
        stripDirty = true
        recording = false
        processing = false
        invalidate()
    }

    fun hideClipboardMode() {
        closeSearch()
        if (!clipboardMode && clipboardItems.isEmpty() && clipboardPreview.isEmpty()) return
        clipboardMode = false
        stripDirty = true
        clipboardPreview = ""
        clipboardItems = emptyList()
        sensitiveClip = false
        clipboardDown = null
        invalidate()
    }

    fun isClipboardMode(): Boolean = clipboardMode

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val desired = desiredHeight(width)
        val height = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) {
            MeasureSpec.getSize(heightMeasureSpec)
        } else {
            resolveSize(desired, heightMeasureSpec)
        }
        setMeasuredDimension(width, height)
    }

    private fun currentSpec() = KeyboardLayouts.specFor(page, numberRow, emojiRecents, numberDecimal, numberSigned, phone, shortcut)

    private fun desiredHeight(width: Int): Int {
        val spec = currentSpec()
        val density = resources.displayMetrics.density
        val row = dimens.row * density
        val gap = dimens.gap * density
        val top = dimens.topBar * density
        val bottomPad = 6f * density
        val rowUnits = spec.rows.sumOf { it.heightFactor.toDouble() }.toFloat()
        val content = (top + 4f * density + rowUnits * row + (spec.rows.size - 1) * (gap + dimens.rowGap * density) + bottomPad + bottomInset).toInt()
        val screen = resources.displayMetrics
        val cap = (screen.heightPixels * if (screen.widthPixels > screen.heightPixels) .64f else .56f).toInt()
        return min(content, cap)
    }

    private fun settleLayout() {
        if (geometryDirty) layoutGeometry(width, height) else if (stripDirty) layoutStrip(width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        traceWord.clear()
        layoutGeometry(w, h)
        val options = alternatePopup
        val key = alternateKey
        if (options != null && key != null) {
            val rect = keyById[key.stableId]
            if (rect != null) layoutPopup(rect, options.size) else clearModalGesture()
        }
    }

    private fun layoutGeometry(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        geometryDirty = false
        // Keep narrow windows usable even when a smaller width was saved on a tablet.
        keyAreaWidth = maxOf(width * widthPercent / 100f, min(width.toFloat(), 280f * resources.displayMetrics.density))
        val leftEdge = (width - keyAreaWidth) * (alignment + 1) / 2f
        val density = resources.displayMetrics.density
        val spec = currentSpec()
        val topBar = dimens.topBar * density
        val contentTop = topBar + 4f * density
        val gap = dimens.gap * density
        val sidePad = dimens.sidePad * density
        val rowCount = spec.rows.size.coerceAtLeast(1)
        val availableHeight = (height - contentTop - 6f * density - bottomInset).coerceAtLeast(1f)
        val rowUnits = spec.rows.sumOf { it.heightFactor.toDouble() }.toFloat().coerceAtLeast(0.1f)
        val rowGap = gap + dimens.rowGap * density
        val unitHeight = ((availableHeight - (rowCount - 1) * rowGap) / rowUnits).coerceAtLeast(1f)

        val newRects = ArrayList<Pair<Key, RectF>>(40)
        val rows = ArrayList<MutableList<Pair<Key, RectF>>>(spec.rows.size)
        keyById.clear()
        var y = contentTop
        for (original in spec.rows) {
            val row = if (split && keyAreaWidth >= 520f*density && !numericOnly && page != KeyboardPage.NUMBER &&
                original.keys.any { it.action == KeyAction.SPACE }) {
                original.copy(keys = original.keys.flatMap { key ->
                    if (key.action == KeyAction.SPACE) listOf(key.copy(weight = 1.4f, id = "space-left"),
                        key.copy(weight = 2.6f, id = "space-right")) else listOf(key)
                })
            } else original
            val totalWeight = row.keys.sumOf { it.weight.toDouble() }.toFloat() + row.sideInset * 2f
            val divide = if (split && keyAreaWidth >= 520f*density && !numericOnly && page != KeyboardPage.NUMBER)
                minOf(176f*density, keyAreaWidth*.2f) else 0f
            val middle = (row.keys.size + 1) / 2
            val usable = keyAreaWidth - divide - 2f * sidePad - gap * (row.keys.size - 1)
            val leftWeight = row.keys.take(middle).sumOf { it.weight.toDouble() }.toFloat() + row.sideInset
            val halfWidth = (keyAreaWidth - divide)/2 - sidePad
            val unit = if (divide == 0f) usable / totalWeight else (halfWidth - (middle-1)*gap) / leftWeight
            val rightUnit = if (divide == 0f) unit else
                (halfWidth - (row.keys.size-middle-1)*gap) / (totalWeight-leftWeight)
            var x = leftEdge + sidePad + row.sideInset * unit
            val rowRects = ArrayList<Pair<Key, RectF>>(row.keys.size)
            val rowHeight = (unitHeight * row.heightFactor).coerceAtLeast(1f)
            for ((index, key) in row.keys.withIndex()) {
                if (index == middle && divide > 0f) x = leftEdge + keyAreaWidth/2 + divide/2
                val w = (if (index < middle) unit else rightUnit) * key.weight
                val rect = RectF(x, y, x + w, y + rowHeight)
                newRects.add(key to rect)
                rowRects.add(key to rect)
                keyById[key.stableId] = rect
                x += w + gap
            }
            rows.add(rowRects)
            y += rowHeight + rowGap
        }
        keyRects = newRects
        // Tile the whole key area: adjacent keys meet at the midpoint of the
        // visual gap, first/last keys reach the view edge, and rows meet at
        // their vertical midpoint. This removes dead strips and gap ties.
        val touchRects = ArrayList<Pair<Key, RectF>>(newRects.size)
        for ((rowIndex, rowRects) in rows.withIndex()) {
            for ((index, entry) in rowRects.withIndex()) {
                val (key, rect) = entry
                val left = if (index > 0 && rect.left - rowRects[index-1].second.right > gap + 1f) rect.left - gap/2
                    else if (index == 0) leftEdge else (rowRects[index - 1].second.right + rect.left) / 2f
                val right = if (index < rowRects.lastIndex && rowRects[index+1].second.left - rect.right > gap + 1f) rect.right + gap/2
                    else if (index == rowRects.lastIndex) leftEdge + keyAreaWidth else (rect.right + rowRects[index + 1].second.left) / 2f
                val top = if (rowIndex == 0) contentTop else (rows[rowIndex - 1].first().second.bottom + rect.top) / 2f
                val bottom = if (rowIndex == rows.lastIndex) (height - bottomInset).toFloat() else (rect.bottom + rows[rowIndex + 1].first().second.top) / 2f
                touchRects.add(key to RectF(left, top, right, bottom))
            }
        }
        keyTouchRects = touchRects
        val radius = dimens.keyRadius * density
        faces = Array(newRects.size) { i -> Face(newRects[i].first, newRects[i].second, radius) }
        facesDirty = true
        forgetPresses()
        layoutStrip(width, height)
    }

    /** The bar above the keys, and the clipboard that opens in their place. */
    private fun layoutStrip(width: Int, height: Int) {
        stripDirty = false
        val density = resources.displayMetrics.density
        val topBar = dimens.topBar * density
        val sidePad = dimens.sidePad * density
        val leftEdge = (width - keyAreaWidth) * (alignment + 1) / 2f
        val rightEdge = leftEdge + keyAreaWidth
        val micCx = rightEdge - dimens.topBarMicCenterFromRight * density
        val gearCx = rightEdge - dimens.topBarGearCenterFromRight * density
        val clipCx = rightEdge - 112f * density
        val topCy = topBar / 2f
        val micR = dimens.micRadius * density
        micRect = RectF(micCx - micR, topCy - micR, micCx + micR, topCy + micR)
        gearRect = RectF(gearCx - micR, topCy - micR, gearCx + micR, topCy + micR)
        clipRect = RectF(clipCx - micR, topCy - micR, clipCx + micR, topCy + micR)

        val suggestionTop = (topBar - dimens.suggestionHeight * density) / 2f
        suggestionRect = RectF(
            leftEdge + sidePad + 4f * density,
            suggestionTop,
            max(sidePad + 40f * density, clipCx - micR - 8f * density),
            suggestionTop + dimens.suggestionHeight * density,
        )
        if (clipboardMode) layoutClipboardRects(width, height, density)

        suggestionRects.clear()
        if (suggestions.isNotEmpty() && (!undoAvailable || swipeChoices) && !voiceMode && !clipboardMode) {
            val chipGap = 6f * density
            val innerPad = if (undoAvailable) 28f * density else 0f
            val space = suggestionRect.width() - innerPad * 2f - chipGap * (suggestions.size - 1)
            val largeFirst = suggestions.size > 1 && ' ' in suggestions.first() && space > 180*density
            val extra = if (largeFirst) space*.32f else 0f
            val chipWidth = (space-extra) / suggestions.size
            val chipHeight = 32f * density
            val top = suggestionRect.centerY() - chipHeight / 2f
            for (i in suggestions.indices) {
                val left = suggestionRect.left + i * (chipWidth + chipGap) + (if (i > 0) extra else 0f)
                suggestionRects.add(RectF(left, top, left + chipWidth + (if (i == 0) extra else 0f), top + chipHeight))
            }
        }
        undoRect = RectF(suggestionRect.right - 52f * density, suggestionRect.top, suggestionRect.right - 4f * density, suggestionRect.bottom)

        cancelRect = RectF(leftEdge, 0f, leftEdge + 52f * density, topBar)
    }

    private fun layoutClipboardRects(width: Int, height: Int, density: Float) {
        clipboardRects.clear()
        val gap = 8*density
        val top = dimens.topBar*density
        val columns = if (width >= 560*density) 3 else 2
        val step = (width - gap) / columns
        val row = 68*density
        clipboardRects["close"] = RectF(width - 58*density, 0f, width.toFloat(), top)
        var y = top
        if (clipboardPreview.isNotEmpty() || sensitiveClip) {
            clipboardRects["current"] = RectF(gap, y, width-gap, y+row-gap)
            y += row
        }
        for (i in clipboardItems.indices) {
            val x = gap + (i % columns)*step
            val t = y + (i / columns)*row
            clipboardRects["item$i"] = RectF(x, t, x+step-gap, t+row-gap)
        }
        val rows = (clipboardItems.size + columns - 1) / columns
        maxClipScroll = (y + rows*row - height + bottomInset).coerceAtLeast(0f)
        clipScroll = clipScroll.coerceAtMost(maxClipScroll)
    }

    private val textFace = font(R.font.parakey_text, "sans-serif")
    private val mediumFace = font(R.font.parakey_medium, "sans-serif-medium")

    private fun font(id: Int, fallback: String): Typeface =
        runCatching { resources.getFont(id) }.getOrNull() ?: Typeface.create(fallback, Typeface.NORMAL)

    /** One key, measured and coloured, so that drawing it needs no decisions. */
    private class Face(val key: Key, val rect: RectF, radius: Float) {
        val shape = Path().setSoftRect(rect.left, rect.top, rect.right, rect.bottom, radius)
        var fill = 0
        var pressed = 0
        var ink = 0
        var icon = KeyIcon.NONE
        var label = ""
        var typeface: Typeface? = null
        var size = 0f
        var baseline = 0f
        var releasedAt = 0L
    }

    private var faces = emptyArray<Face>()
    private var facesDirty = true
    private val layer = if (Build.VERSION.SDK_INT >= 29) KeyLayer() else null

    private fun prepareFaces() {
        facesDirty = false
        if (Build.VERSION.SDK_INT >= 29) layer?.forget()
        val density = resources.displayMetrics.density
        for (face in faces) {
            val key = face.key
            face.fill = when {
                key.accent -> palette.accent
                key.special -> palette.special
                key.numberRow -> palette.digit
                else -> palette.key
            }
            face.pressed = when {
                key.accent -> palette.accentPressed
                key.special -> palette.specialPressed
                else -> palette.keyPressed
            }
            val named = key.action == KeyAction.ENTER && enterLabel.isNotEmpty()
            face.icon = when {
                named -> KeyIcon.NONE
                key.action != KeyAction.SHIFT -> key.icon
                shift == ShiftState.CAPS -> KeyIcon.CAPS
                shift == ShiftState.ON -> KeyIcon.SHIFTED
                else -> KeyIcon.SHIFT
            }
            face.ink = when {
                key.accent -> palette.onAccent
                key.action == KeyAction.SHIFT && shift != ShiftState.OFF -> palette.accent
                key.action == KeyAction.SPACE -> palette.hint
                else -> palette.text
            }
            if (face.icon != KeyIcon.NONE) continue
            face.label = when {
                named -> enterLabel
                key.action == KeyAction.SPACE -> "space"
                else -> KeyboardLayouts.displayLabel(key, page, shift)
            }
            face.typeface = if (key.special) mediumFace else textFace
            var size = density * when {
                page == KeyboardPage.EMOJI && !key.special && key.action == KeyAction.CHARACTER -> dimens.emojiSize
                key.action == KeyAction.SPACE -> 14f
                page == KeyboardPage.NUMBER && key.action == KeyAction.CHARACTER -> 29f
                key.special -> dimens.specialSize
                key.numberRow -> dimens.letterSize * .82f
                else -> dimens.letterSize
            }
            size = min(size, face.rect.height() * .76f)
            textPaint.typeface = face.typeface
            textPaint.textSize = size
            if (named) {
                size *= min(1f, (face.rect.width() - 8 * density) / textPaint.measureText(face.label))
                textPaint.textSize = size
            }
            face.size = size
            face.baseline = face.rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
        }
    }

    private fun drawFace(canvas: Canvas, face: Face, fill: Int) {
        paint.style = Paint.Style.FILL
        paint.color = fill
        canvas.drawPath(face.shape, paint)
        val ink = if (cursorMode) colorWithAlpha(face.ink, 70) else face.ink
        val rect = face.rect
        if (face.icon != KeyIcon.NONE) {
            val density = resources.displayMetrics.density
            val size = min(23f * density, min(rect.width(), rect.height()) * .62f)
            drawIcon(canvas, face.icon, rect.centerX(), rect.centerY(), size, ink)
        } else if (face.label.isNotEmpty()) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.typeface = face.typeface
            textPaint.textSize = face.size
            textPaint.color = ink
            canvas.drawText(face.label, rect.centerX(), face.baseline, textPaint)
        }
    }

    private fun drawRestingKeys(canvas: Canvas) {
        val drop = resources.displayMetrics.density
        paint.style = Paint.Style.FILL
        paint.color = palette.shadow
        if (Color.alpha(palette.shadow) > 0) {
            canvas.save()
            canvas.translate(0f, drop)
            for (face in faces) canvas.drawPath(face.shape, paint)
            canvas.restore()
        }
        for (face in faces) drawFace(canvas, face, face.fill)
    }

    private fun isDown(key: Key): Boolean {
        if (gliding) return false // The trail shows where the finger is.
        if (pressedKey == key) return true
        if (secondaryPresses.isEmpty()) return false
        return secondaryPresses.values.any { it.first == key }
    }

    private fun faceOf(key: Key?): Face? = if (key == null) null else faces.firstOrNull { it.key == key }

    private fun animated() = android.animation.ValueAnimator.areAnimatorsEnabled()

    private fun markReleased(key: Key) {
        if (!privateField && animated()) faceOf(key)?.releasedAt = SystemClock.uptimeMillis()
    }

    private fun forgetPresses() {
        bubble = null
        for (face in faces) face.releasedAt = 0L
    }

    /** Only the keys being touched, and the ones just let go, are drawn on top of the resting picture. */
    private fun drawTouchedKeys(canvas: Canvas, now: Long) {
        for (face in faces) {
            if (isDown(face.key)) {
                drawFace(canvas, face, face.pressed)
            } else if (face.releasedAt > 0L) {
                val gone = (now - face.releasedAt) / RELEASE_MS
                if (gone >= 1f) face.releasedAt = 0L else {
                    drawFace(canvas, face, mix(face.pressed, face.fill, easeOut(gone)))
                    postInvalidateOnAnimation()
                }
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        settleLayout()
        if (facesDirty) prepareFaces()
        canvas.drawColor(palette.background)
        when {
            clipboardMode && search == null -> drawClipboardPanel(canvas)
            else -> drawKeyboard(canvas)
        }
    }

    private fun drawKeyboard(canvas: Canvas) {
        val panel = search
        val density = resources.displayMetrics.density
        val now = SystemClock.uptimeMillis()
        val strip = dimens.topBar * density
        val entered = if (canvas.isHardwareAccelerated && animated()) easeOut((now - stripChangedAt) / 200f) else 1f
        val saved = canvas.saveCount
        if (entered < 1f) {
            canvas.saveLayerAlpha(0f, 0f, width.toFloat(), strip, (entered * 255).toInt())
            canvas.translate(0f, (1 - entered) * 5 * density)
            postInvalidateOnAnimation()
        }
        when {
            panel != null -> panel.draw(canvas, palette, width, strip, density, mediumFace)
            voiceMode -> drawVoiceBar(canvas, now)
            page == KeyboardPage.EMOJI && !privateField -> {
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.typeface = mediumFace
                textPaint.color = palette.accent
                textPaint.textSize = 15 * density
                canvas.drawText("Search emoji", width / 2f, middle(strip / 2), textPaint)
            }
            else -> drawTopBar(canvas)
        }
        canvas.restoreToCount(saved)

        if (Build.VERSION.SDK_INT >= 29 && layer != null && canvas.isHardwareAccelerated) {
            layer.draw(canvas, width, height) { drawRestingKeys(it) }
        } else drawRestingKeys(canvas)
        drawTouchedKeys(canvas, now)

        drawTrail(canvas, now)
        if (alternatePopup != null) drawAlternatePopup(canvas, now) else drawBubble(canvas, now)
        if (cursorMode) drawCursorHint(canvas)
    }

    /** The baseline that centres the current text on [y]. */
    private fun middle(y: Float) = y - (textPaint.descent() + textPaint.ascent()) / 2f

    private val card = Path()

    private fun drawCard(canvas: Canvas, r: RectF, radius: Float, fill: Int, edge: Boolean = true) {
        paint.style = Paint.Style.FILL
        card.setSoftRect(r.left, r.top, r.right, r.bottom, radius)
        if (edge && Color.alpha(palette.shadow) > 0) {
            val drop = resources.displayMetrics.density
            paint.color = palette.shadow
            canvas.translate(0f, drop)
            canvas.drawPath(card, paint)
            canvas.translate(0f, -drop)
        }
        paint.color = fill
        canvas.drawPath(card, paint)
    }

    /** A surface held above the keys: the letter you are pressing, or its accents. */
    private fun drawRaised(canvas: Canvas, r: RectF, radius: Float, alpha: Float = 1f) {
        // Plain round rectangles: these are redrawn at a new size on every frame while they spring.
        val density = resources.displayMetrics.density
        paint.style = Paint.Style.FILL
        paint.color = faded(palette.lift, alpha)
        for (step in 3 downTo 1) {
            val spread = step * density
            canvas.drawRoundRect(r.left - spread, r.top - spread + 2 * density, r.right + spread, r.bottom + spread + 2 * density,
                radius + spread, radius + spread, paint)
        }
        paint.color = faded(palette.raised, alpha)
        canvas.drawRoundRect(r, radius, radius, paint)
    }

    private fun faded(color: Int, alpha: Float) = if (alpha >= 1f) color else colorWithAlpha(color, (Color.alpha(color) * alpha).toInt())

    private fun drawTopBar(canvas: Canvas) {
        val density = resources.displayMetrics.density
        if (suggestionRects.isNotEmpty() && (!undoAvailable || swipeChoices)) {
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.textSize = 15.5f * density
            paint.style = Paint.Style.FILL
            for (i in suggestionRects.indices) {
                val rect = suggestionRects[i]
                if (pressedTopBar == "suggestion" && pressedSuggestionRect == rect) {
                    drawCard(canvas, rect, 10 * density, palette.special, edge = false)
                } else if (i > 0) {
                    paint.color = colorWithAlpha(palette.hint, 60)
                    canvas.drawRect(rect.left - 3.5f * density, rect.top + 7 * density, rect.left - 2.5f * density, rect.bottom - 7 * density, paint)
                }
                textPaint.typeface = if (i == 0) mediumFace else textFace
                textPaint.color = if (i == 0) palette.text else palette.suggestionText
                val word = suggestions[i]
                val room = rect.width() - 10 * density
                val label = if (textPaint.measureText(word) <= room) word else
                    TextUtils.ellipsize(word, textPaint, room, TextUtils.TruncateAt.END).toString()
                canvas.drawText(label, rect.centerX(), middle(rect.centerY()), textPaint)
            }
        } else {
            textPaint.textAlign = Paint.Align.LEFT
            textPaint.textSize = 14f * density
            textPaint.typeface = textFace
            textPaint.color = palette.suggestionText
            val left = suggestionRect.left + 12 * density
            val right = if (undoAvailable) undoRect.left - 6 * density else suggestionRect.right - 4 * density
            val shown = TextUtils.ellipsize(statusText, textPaint, (right - left).coerceAtLeast(0f), TextUtils.TruncateAt.END).toString()
            canvas.drawText(shown, left, middle(suggestionRect.centerY()), textPaint)
        }

        if (undoAvailable) {
            drawCard(canvas, undoRect, 10 * density,
                colorWithAlpha(palette.accent, if (pressedTopBar == "undo") 70 else 34), edge = false)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = palette.accent
            textPaint.textSize = 14f * density
            textPaint.typeface = mediumFace
            canvas.drawText("Undo", undoRect.centerX(), middle(undoRect.centerY()), textPaint)
        }

        val held = pressedTopBar == "mic"
        paint.style = Paint.Style.FILL
        paint.color = if (!micEnabled) palette.special else if (held) palette.accentPressed else palette.accent
        val r = micRect.width() / 2 * if (held) .94f else 1f
        canvas.drawCircle(micRect.centerX(), micRect.centerY(), r, paint)
        drawIcon(canvas, KeyIcon.MIC, micRect.centerX(), micRect.centerY(), 20 * density,
            if (micEnabled) palette.onAccent else palette.hint)
        if (!micEnabled) {
            paint.color = palette.hint
            paint.strokeWidth = 1.75f * density
            val reach = 7.5f * density
            canvas.drawLine(micRect.centerX() - reach, micRect.centerY() + reach, micRect.centerX() + reach, micRect.centerY() - reach, paint)
        }
        if (!privateField) drawTool(canvas, KeyIcon.CLIP, clipRect, "clip")
        drawTool(canvas, KeyIcon.GEAR, gearRect, "gear")
    }

    private fun drawTool(canvas: Canvas, icon: KeyIcon, rect: RectF, name: String) {
        if (pressedTopBar == name) {
            paint.style = Paint.Style.FILL
            paint.color = palette.special
            canvas.drawCircle(rect.centerX(), rect.centerY(), rect.width() / 2, paint)
        }
        drawIcon(canvas, icon, rect.centerX(), rect.centerY(), 22 * resources.displayMetrics.density, palette.suggestionText)
    }

    private fun drawIcon(canvas: Canvas, icon: KeyIcon, cx: Float, cy: Float, size: Float, color: Int) {
        paint.color = color
        KeyIcons.draw(canvas, icon, cx, cy, size, 1.75f * resources.displayMetrics.density, paint)
    }

    private fun clipText(name: String): String = if (name == "current") clipboardPreview else
        name.removePrefix("item").toIntOrNull()?.let { clipboardItems.getOrNull(it) }.orEmpty()

    private fun drawClipboardPanel(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val close = clipboardRects.getValue("close")
        val cy = close.centerY()
        textPaint.isFakeBoldText = false
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = 18*d
        textPaint.typeface = mediumFace
        textPaint.color = palette.text
        canvas.drawText("Clipboard", 16*d, cy-(textPaint.ascent()+textPaint.descent())/2, textPaint)
        if (clipboardItems.isNotEmpty()) {
            textPaint.color = palette.accent
            textPaint.textSize = 14*d
            textPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText("Search", close.left-10*d, cy-(textPaint.ascent()+textPaint.descent())/2, textPaint)
            textPaint.textAlign = Paint.Align.LEFT
        }
        val cx = close.centerX()
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.8f*d
        paint.color = palette.text
        canvas.drawRoundRect(cx-11*d, cy-8*d, cx+11*d, cy+8*d, 3*d, 3*d, paint)
        for (i in -2..2) for (j in -1..0) canvas.drawPoint(cx+i*3.8f*d, cy+j*3.7f*d, paint)
        canvas.drawLine(cx-5*d, cy+4*d, cx+5*d, cy+4*d, paint)
        paint.style = Paint.Style.FILL
        canvas.save()
        canvas.clipRect(0f, close.bottom, width.toFloat(), (height-bottomInset).toFloat())
        canvas.translate(0f, -clipScroll)
        textPaint.textSize = 15*d
        for ((name, rect) in clipboardRects) {
            if (name == "close" || rect.bottom < close.bottom+clipScroll || rect.top > height+clipScroll) continue
            val current = name == "current"
            val color = if (name == clipboardDown) palette.keyPressed else palette.key
            drawCard(canvas, rect, 14*d, color, name != clipboardDown)
            var left = rect.left + 14*d
            if (current) {
                drawIcon(canvas, KeyIcon.CLIP, left+8*d, rect.centerY(), 21*d, palette.accent)
                left += 29*d
            }
            textPaint.typeface = if (current) mediumFace else textFace
            textPaint.color = palette.text
            val text = if (current && sensitiveClip) "Paste sensitive clip" else clipText(name).take(512).replace('\n', ' ')
            val room = rect.right - left - 12*d
            val n = textPaint.breakText(text, true, room, null)
            val baseline = rect.centerY() - (textPaint.ascent()+textPaint.descent())/2
            if (n >= text.length) {
                canvas.drawText(text, left, baseline, textPaint)
            } else {
                val split = text.lastIndexOf(' ', n).takeIf { it > n/2 } ?: n
                canvas.drawText(text, 0, split, left, baseline-10*d, textPaint)
                val tail = TextUtils.ellipsize(text.substring(split).trimStart(), textPaint, room, TextUtils.TruncateAt.END)
                canvas.drawText(tail.toString(), left, baseline+10*d, textPaint)
            }
        }
        if (clipboardRects.size == 1) {
            val y = (height-bottomInset+close.bottom)/2
            drawIcon(canvas, KeyIcon.CLIP, width/2f, y-18*d, 30*d, palette.hint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = palette.hint
            canvas.drawText("Copy text to paste it here", width/2f, y+20*d, textPaint)
        }
        canvas.restore()
    }

    private var bubble: Face? = null
    private var bubbleLabel = ""
    private var bubbleAt = 0L
    private var bubbleLeftAt = 0L
    private val bubbleBounds = RectF()

    private fun shownInBubble(key: Key?) = key != null && previews && !gliding && !cursorMode && !privateField &&
        !voiceMode && page != KeyboardPage.NUMBER && page != KeyboardPage.EMOJI &&
        key.action == KeyAction.CHARACTER && !key.special

    /** The letter under your finger. It grows out of its key, and stays a moment after you let go. */
    private fun drawBubble(canvas: Canvas, now: Long) {
        val target = if (shownInBubble(pressedKey)) faceOf(pressedKey) else null
        if (target != null && target !== bubble || target != null && bubbleLeftAt > 0L) {
            bubbleAt = if (bubble == null || bubbleLeftAt > 0L) now else 0L
            bubble = target
            bubbleLabel = target.label
            bubbleLeftAt = 0L
        } else if (target == null && bubble != null && bubbleLeftAt == 0L) {
            bubbleLeftAt = now
        }
        val face = bubble ?: return
        val moves = canvas.isHardwareAccelerated && animated()
        var alpha = 1f
        if (bubbleLeftAt > 0L) {
            alpha = if (moves) 1f - easeOut((now - bubbleLeftAt - BUBBLE_HOLD_MS) / BUBBLE_FADE_MS) else 0f
            if (alpha <= .01f) {
                bubble = null
                return
            }
            postInvalidateOnAnimation()
        }
        val grown = if (moves && now - bubbleAt < 400) spring(now - bubbleAt).also { postInvalidateOnAnimation() } else 1f
        val density = resources.displayMetrics.density
        val rect = face.rect
        val w = max(rect.width() + 12 * density, 46 * density)
        val h = 52 * density
        val cx = rect.centerX().coerceIn(w / 2 + 2 * density, max(w / 2 + 2 * density, width - w / 2 - 2 * density))
        val bottom = max(rect.top - 5 * density, h + 2 * density)
        bubbleBounds.set(cx - w / 2, bottom - h, cx + w / 2, bottom)
        val saved = canvas.save()
        val scale = .84f + .16f * grown
        canvas.scale(scale, scale, cx, bottom)
        drawRaised(canvas, bubbleBounds, 13 * density, alpha)
        textPaint.color = faded(palette.text, alpha)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 28 * density
        textPaint.typeface = textFace
        canvas.drawText(bubbleLabel, cx, middle(bubbleBounds.centerY()), textPaint)
        canvas.restoreToCount(saved)
    }

    private val trail = Path()
    private var trailLeftAt = 0L

    private fun drawTrail(canvas: Canvas, now: Long) {
        var alpha = 165
        if (gliding) {
            // One line through the middles of the samples, so joins are never darker than the rest.
            trail.rewind()
            val from = max(0, trace.size - 90)
            trail.moveTo(trace[from].x, trace[from].y)
            for (i in from + 1 until trace.size) {
                val a = trace[i - 1]
                val b = trace[i]
                trail.quadTo(a.x, a.y, (a.x + b.x) / 2, (a.y + b.y) / 2)
            }
            trailLeftAt = 0L
        } else {
            if (trailLeftAt == 0L) return
            val gone = (now - trailLeftAt) / 170f
            if (gone >= 1f || !animated() || trail.isEmpty) {
                trailLeftAt = 0L
                trail.rewind()
                return
            }
            alpha = (alpha * (1 - easeOut(gone))).toInt()
            postInvalidateOnAnimation()
        }
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 6 * resources.displayMetrics.density
        paint.color = colorWithAlpha(palette.accent, alpha)
        canvas.drawPath(trail, paint)
        paint.style = Paint.Style.FILL
    }

    private fun drawVoiceBar(canvas: Canvas, now: Long) {
        val d = resources.displayMetrics.density
        val y = micRect.centerY()
        val x = cancelRect.centerX()
        val moves = animated()
        paint.style = Paint.Style.FILL
        paint.color = if (pressedTopBar == "cancel") palette.specialPressed else palette.special
        canvas.drawCircle(x, y, 17 * d, paint)
        paint.color = palette.text
        paint.strokeWidth = 1.75f * d
        canvas.drawLine(x - 5 * d, y - 5 * d, x + 5 * d, y + 5 * d, paint)
        canvas.drawLine(x - 5 * d, y + 5 * d, x + 5 * d, y - 5 * d, paint)
        textPaint.textSize = 15 * d
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = palette.text
        textPaint.typeface = mediumFace
        val left = cancelRect.right + 4 * d
        val room = (micRect.left - left - 16 * d).coerceAtLeast(0f)
        val label = TextUtils.ellipsize(statusText, textPaint, room, TextUtils.TruncateAt.END).toString()
        canvas.drawText(label, left, middle(y), textPaint)

        // Newest sound on the right. Quiet is a row of dots, and speech stands up out of it.
        val step = 5 * d
        val start = left + textPaint.measureText(label) + 16 * d
        val end = micRect.left - 14 * d
        val count = ((end - start) / step).toInt().coerceIn(0, amplitudes.size - 1)
        val slide = if (moves && recording) ((now - amplitudeAt) / AMPLITUDE_MS).coerceIn(0f, 1f) else 1f
        val wave = (now % 1400) / 1400f * (count + 12) - 6
        paint.strokeWidth = 2.5f * d
        for (i in 0..count) {
            val at = end - (count - i) * step + (if (recording) (1 - slide) * step else 0f)
            if (at < start || at > end + .5f) continue
            var h = .1f * d
            if (recording) {
                val level = amplitudes[(amplitudeIndex - 1 - (count - i) + 2 * amplitudes.size) % amplitudes.size]
                val height = Math.pow(level.toDouble(), .8).toFloat() * 13 * d
                h += if (i == count) height * easeOut(slide) else height
            } else if (processing && moves) {
                val off = i - wave
                h += 5 * d * kotlin.math.exp(-off * off / 9)
            }
            val edge = ((at - start) / (6 * step)).coerceIn(.15f, 1f)
            paint.color = colorWithAlpha(palette.accent, (255 * edge).toInt())
            canvas.drawLine(at, y - h, at, y + h, paint)
        }

        val cx = micRect.centerX()
        if (recording) {
            val latest = amplitudes[(amplitudeIndex - 1 + amplitudes.size) % amplitudes.size]
            loudness += (latest - loudness) * .18f
            if (moves) {
                paint.color = colorWithAlpha(palette.accent, 52)
                canvas.drawCircle(cx, y, micRect.width() / 2 + loudness.coerceIn(0f, 1f) * 6 * d, paint)
            }
            paint.color = if (pressedTopBar == "mic") palette.accentPressed else palette.accent
            canvas.drawCircle(cx, y, micRect.width() / 2, paint)
            paint.color = palette.onAccent
            card.setSoftRect(cx - 6 * d, y - 6 * d, cx + 6 * d, y + 6 * d, 2.5f * d)
            canvas.drawPath(card, paint)
        } else {
            paint.color = colorWithAlpha(palette.accent, 40)
            canvas.drawCircle(cx, y, micRect.width() / 2, paint)
            drawIcon(canvas, KeyIcon.MIC, cx, y, 20 * d, palette.accent)
        }
        if (moves && (recording || processing)) postInvalidateOnAnimation()
    }

    private fun topBarTarget(x: Float, y: Float): String? {
        if (voiceMode) return when {
            cancelRect.contains(x, y) -> "cancel"
            recording && x >= micRect.left - 6 * resources.displayMetrics.density && y < 2 * micRect.centerY() -> "mic"
            else -> null
        }
        if (y >= micRect.centerY() * 2) return null
        val slop = 8f * resources.displayMetrics.density
        var best: String? = null
        var bestDistance = Float.MAX_VALUE
        fun consider(name: String, rect: RectF) {
            if (x < rect.left - slop || x >= rect.right + slop || y < rect.top - slop || y >= rect.bottom + slop) return
            val distance = hypot(x - rect.centerX(), y - rect.centerY())
            if (distance < bestDistance) {
                bestDistance = distance
                best = name
            }
        }
        if (micEnabled) consider("mic", micRect)
        consider("gear", gearRect)
        if (!privateField) consider("clip", clipRect)
        return best
    }

    private fun suggestionAt(x: Float, y: Float): Int {
        val slop = 4f * resources.displayMetrics.density
        return suggestionRects.indexOfFirst {
            x >= it.left - slop && x < it.right + slop && y >= it.top - slop && y < it.bottom + slop
        }
    }

    private val alternatesByKey: Map<String, List<String>> = mapOf(
        "a" to listOf("á", "à", "â", "ä", "ã", "å"),
        "e" to listOf("é", "è", "ê", "ë", "ē"),
        "i" to listOf("í", "ì", "î", "ï", "ī"),
        "o" to listOf("ó", "ò", "ô", "ö", "õ", "ø"),
        "u" to listOf("ú", "ù", "û", "ü", "ū"),
        "c" to listOf("ç", "ć", "č"),
        "n" to listOf("ñ", "ń"),
        "s" to listOf("ß", "ś", "š"),
        "y" to listOf("ý", "ÿ"),
        "z" to listOf("ź", "ž", "ż"),
        "l" to listOf("ł", "ĺ"),
        "d" to listOf("ď", "đ"),
        "t" to listOf("ť", "þ"),
        "," to listOf(";", ":", "…"),
        "." to listOf("!", "?", "…"),
        "'" to listOf("’", "‘", "“", "”"),
        "-" to listOf("–", "—", "·"),
        "1" to listOf("!", "¡"),
        "2" to listOf("@", "º"),
        "3" to listOf("#", "£"),
        "4" to listOf("$", "¢"),
        "5" to listOf("%", "‰"),
        "6" to listOf("^", "&"),
        "7" to listOf("&", "¶"),
        "8" to listOf("*", "•"),
        "9" to listOf("(", "["),
        "0" to listOf(")", "]"),
        "?" to listOf("¿", "‽"),
        "!" to listOf("¡", "‽"),
        "/" to listOf("\\", "|"),
        "$" to listOf("€", "£", "₹", "¥", "₩"),
        "@" to listOf(".com", ".org", ".net", ".edu", ".com.au"),
    )

    private fun alternatesFor(key: Key): List<String> {
        if (key.action != KeyAction.CHARACTER || page == KeyboardPage.EMOJI || page == KeyboardPage.NUMBER) return emptyList()
        if (shortcut == "/" && key.output == ".") return listOf(".com", ".org", ".net", ".io", ".com.au")
        val values = alternatesByKey[key.output] ?: return emptyList()
        val upper = page == KeyboardPage.LETTERS && shift != ShiftState.OFF &&
            key.output.length == 1 && key.output[0].isLetter()
        return if (upper) values.map { if (it == "ß") "ẞ" else it.uppercase() } else values
    }

    private fun cancelPendingLongPress() {
        longPressRunnable?.let { handler.removeCallbacks(it) }
        longPressRunnable = null
    }

    private fun scheduleLongPress(key: Key, rect: RectF) {
        cancelPendingLongPress()
        val options = alternatesFor(key)
        val runnable = when {
            key.action == KeyAction.SPACE -> Runnable { beginCursorMode() }
            options.isNotEmpty() -> Runnable { openAlternatePopup(key, rect, options) }
            else -> null
        } ?: return
        longPressRunnable = runnable
        handler.postDelayed(runnable, holdDelay)
    }

    private fun beginCursorMode() {
        if (pressedKey?.action != KeyAction.SPACE) return
        cursorMode = true
        keysChanged()
        longPressFired = true
        cursorAnchorX = lastDownX
        longFeedback()
        invalidate()
    }

    private fun openAlternatePopup(key: Key, rect: RectF, options: List<String>) {
        if (pressedKey?.stableId != key.stableId || options.isEmpty()) return
        alternateKey = key
        alternatePopup = options
        alternateSelected = -1
        layoutPopup(rect, options.size)
        popupAt = SystemClock.uptimeMillis()
        longPressFired = true
        longFeedback()
        invalidate()
    }

    private fun layoutPopup(keyRect: RectF, count: Int) {
        val density = resources.displayMetrics.density
        val cellW = 34f * density
        val cellH = 44f * density
        val gap = 4f * density
        val pad = 5f * density
        val w = count * cellW + (count - 1) * gap + 2f * pad
        val h = cellH + 2f * pad
        val left = (keyRect.centerX() - w / 2f).coerceIn(8f * density, max(8f * density, width - w - 8f * density))
        var top = keyRect.top - h - 6f * density
        if (top < 2f * density) top = keyRect.bottom + 6f * density
        top = top.coerceAtMost(max(2f * density, height - h - 2f * density))
        popupBounds.set(left, top, left + w, top + h)
        popupCells.clear()
        for (i in 0 until count) {
            val x = left + pad + i * (cellW + gap)
            popupCells.add(RectF(x, top + pad, x + cellW, top + pad + cellH))
        }
    }

    private fun updateAlternateSelection(x: Float, y: Float) {
        if (popupCells.isEmpty()) return
        if (y < popupBounds.top || y > popupBounds.bottom) {
            setAlternateSelected(-1)
            return
        }
        val density = resources.displayMetrics.density
        var best = 0
        var bestDistance = Float.MAX_VALUE
        for (i in popupCells.indices) {
            val cell = popupCells[i]
            val distance = when {
                x < cell.left -> cell.left - x
                x > cell.right -> x - cell.right
                else -> 0f
            }
            if (distance < bestDistance) {
                bestDistance = distance
                best = i
            }
        }
        setAlternateSelected(if (bestDistance > 1f) -1 else best)
    }

    private fun setAlternateSelected(index: Int) {
        if (alternateSelected == index) return
        alternateSelected = index
        if (index >= 0) tickFeedback()
        invalidate()
    }

    private fun commitAlternate(x: Float, y: Float) {
        val options = alternatePopup
        val index = alternateSelected
        val key = alternateKey
        val anchor = pressedRect
        if (options != null && index in options.indices) {
            listener?.onAlternate(options[index])
            if (shift == ShiftState.ON) {
                shift = ShiftState.OFF
                keysChanged()
            }
        } else if (key != null && anchor != null && anchor.contains(x, y)) {
            // A stationary long-press release on the key keeps the base character.
            performKey(key)
        }
        pressedKey = null
        pressedRect = null
        pressedPointerId = -1
        clearModalGesture()
        invalidate()
    }

    private fun clearModalGesture() {
        resetGlide()
        cancelPendingLongPress()
        alternatePopup = null
        alternateSelected = -1
        alternateKey = null
        popupCells.clear()
        popupBounds.setEmpty()
        if (cursorMode) keysChanged()
        cursorMode = false
        backspaceWordDeleted = false
        pressStartedOnBackspace = false
        longPressFired = false
    }

    private fun handleCursorMove(x: Float) {
        val step = cursorStep * resources.displayMetrics.density
        var moved = false
        while (abs(x - cursorAnchorX) >= step) {
            val direction = if (x > cursorAnchorX) 1 else -1
            listener?.onCursorMove(direction)
            cursorAnchorX += direction * step
            moved = true
        }
        if (moved) tickFeedback()
    }

    private fun tapFeedback() {
        if (hapticsEnabled && isHapticFeedbackEnabled) {
            val effect = vibration
            val custom = effect != null && vibrator?.hasVibrator() == true &&
                android.provider.Settings.System.getInt(context.contentResolver,
                    android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 1 &&
                runCatching { vibrator?.vibrate(effect) }.isSuccess
            if (custom || performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)) hapticEvents++
        }
        if (soundEnabled) playKeySound()
    }

    private fun longFeedback() {
        if (hapticsEnabled && performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)) {
            hapticEvents++
        }
        if (soundEnabled) playKeySound()
    }

    private fun tickFeedback() {
        if (hapticsEnabled && performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)) {
            hapticEvents++
        }
    }

    private fun playKeySound() = KeySound.play(context)

    private var popupAt = 0L

    private fun drawAlternatePopup(canvas: Canvas, now: Long) {
        val options = alternatePopup ?: return
        if (popupCells.isEmpty()) return
        bubble = null
        val density = resources.displayMetrics.density
        val saved = canvas.save()
        if (canvas.isHardwareAccelerated && animated() && now - popupAt < 400) {
            val scale = .9f + .1f * spring(now - popupAt)
            val anchor = pressedRect?.centerX() ?: popupBounds.centerX()
            canvas.scale(scale, scale, anchor.coerceIn(popupBounds.left, popupBounds.right), popupBounds.bottom)
            postInvalidateOnAnimation()
        }
        drawRaised(canvas, popupBounds, 14 * density)
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 22f * density
        textPaint.typeface = textFace
        for (i in popupCells.indices) {
            val cell = popupCells[i]
            if (i == alternateSelected) drawCard(canvas, cell, 9 * density, palette.accent, edge = false)
            textPaint.color = if (i == alternateSelected) palette.onAccent else palette.text
            val label = options.getOrElse(i) { "" }
            textPaint.textSize = (if (label.length > 2) 13f else 22f) * density
            canvas.drawText(label, cell.centerX(), middle(cell.centerY()), textPaint)
        }
        canvas.restoreToCount(saved)
    }

    /** While the space bar steers the cursor the letters step back and the bar says what it is doing. */
    private fun drawCursorHint(canvas: Canvas) {
        val face = faces.firstOrNull { isDown(it.key) && it.key.action == KeyAction.SPACE }
            ?: faces.firstOrNull { it.key.action == KeyAction.SPACE } ?: return
        val density = resources.displayMetrics.density
        paint.style = Paint.Style.FILL
        paint.color = palette.accent
        canvas.drawPath(face.shape, paint)
        val label = if (face.rect.width() > 130 * density) "←  move cursor  →" else "←  →"
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 14 * density
        textPaint.typeface = mediumFace
        textPaint.color = palette.onAccent
        canvas.drawText(label, face.rect.centerX(), middle(face.rect.centerY()), textPaint)
    }

    private fun resetGlide() {
        if (gliding) trailLeftAt = SystemClock.uptimeMillis()
        glideStart = null
        trace.clear()
        gliding = false
    }

    private fun finishGlide(x: Float, y: Float) {
        val first = glideStart ?: return
        val last = hitTest(x, y)?.first?.output?.singleOrNull() ?: return
        val unit = keyAreaWidth / 10f
        val centres = keyRects.filter { it.first.isLetterKey() }.associate { (key, rect) ->
            key.output[0] to Glide.Point(rect.centerX()/unit, rect.centerY()/unit)
        }
        trace.add(Glide.Point(x, y))
        val samples = trace.map { Glide.Point(it.x/unit, it.y/unit) }
        // Include neighbouring endpoints when the swipe starts or ends near a seam.
        fun nearby(point: Glide.Point, actual: Char) = centres.keys.filter {
            it == actual || centres.getValue(it).distance(point) <= .85f
        }
        val starts = nearby(samples.first(), first)
        val ends = nearby(samples.last(), last)
        val candidates = starts.flatMap { a -> ends.flatMap { b -> SuggestionEngine.glideWords(a, b) } }
        val personal = glideVocabulary.map { it.lowercase() }.filter { it.firstOrNull() in starts && it.lastOrNull() in ends }
        val ranked = Glide.ranked(samples, centres, candidates + personal, glidePredictions, personal).map { word ->
            val spelling = glideVocabulary.firstOrNull { it.equals(word, true) } ?: word
            when (shift) {
                ShiftState.OFF -> spelling
                ShiftState.CAPS -> spelling.uppercase()
                else -> spelling.replaceFirstChar { it.uppercaseChar() }
            }
        }
        val word = ranked.firstOrNull() ?: return
        listener?.onGlide(word)
        if (ranked.size > 1 && undoAvailable && !privateField && showAlternatives) {
            setSuggestions(ranked.drop(1))
            swipeChoices = true
            stripChanged()
        }
    }

    private fun closeSearch() {
        val old = search ?: return
        search = null
        if (!old.clips) setPage(KeyboardPage.EMOJI)
        invalidate()
    }

    private fun openSearch(clips: Boolean) {
        clearModalGesture()
        pressedKey = null
        secondaryPresses.clear()
        search = PanelSearch(clips).also { it.update(clipboardItems) }
        setPage(KeyboardPage.LETTERS)
        invalidate()
    }

    private fun searchTouch(panel: PanelSearch, event: MotionEvent): Boolean {
        val top = event.y < dimens.topBar*resources.displayMetrics.density
        val cell = (event.x*5/width).toInt()
        val key = if (top) null else keyTouchRects.firstOrNull { it.second.contains(event.x, event.y) }?.first
        val target = if (top) "cell$cell" else key?.stableId
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                panel.down = target
                pressedKey = key
                tapFeedback()
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                panel.down = null
                pressedKey = null
            }
            MotionEvent.ACTION_UP -> {
                val accepted = target != null && target == panel.down
                pressedKey = null
                panel.down = null
                if (accepted) {
                    val item = if (top && cell in 1..3) panel.result(cell-1) else null
                    when {
                        item != null -> {
                            closeSearch()
                            if (panel.clips) listener?.onClipboardItem(item) else listener?.onText(item)
                        }
                        top && cell == 4 || key?.action == KeyAction.ENTER -> closeSearch()
                        key?.action == KeyAction.CHARACTER -> panel.query = (panel.query + key.output).take(40)
                        key?.action == KeyAction.SPACE -> panel.query = (panel.query + " ").take(40)
                        key?.action == KeyAction.BACKSPACE -> panel.query = panel.query.dropLast(1)
                        key?.action == KeyAction.SYMBOLS -> setPage(KeyboardPage.SYMBOLS)
                        key?.action == KeyAction.LETTERS -> setPage(KeyboardPage.LETTERS)
                    }
                    panel.update(clipboardItems)
                }
            }
        }
        invalidate()
        return true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!isEnabled) return false
        settleLayout()
        val x = event.x
        val y = event.y
        search?.let { return searchTouch(it, event) }
        if (clipboardMode) {
            val close = clipboardRects.getValue("close")
            val target = when {
                y < close.bottom -> when {
                    close.contains(x, y) -> "close"
                    clipboardItems.isNotEmpty() && x in (close.left-76*resources.displayMetrics.density)..close.left -> "search"
                    else -> null
                }
                y >= height - bottomInset -> null
                else -> clipboardRects.entries.firstOrNull { it.value.contains(x, y + clipScroll) }?.key
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    clipboardDown = target
                    clipDownY = y
                    initialScroll = clipScroll
                }
                MotionEvent.ACTION_MOVE -> if (abs(y-clipDownY) > touchSlop || clipboardDown == null) {
                    clipboardDown = null
                    if (clipDownY >= close.bottom) clipScroll = (initialScroll+clipDownY-y).coerceIn(0f, maxClipScroll)
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> clipboardDown = null
                MotionEvent.ACTION_UP -> {
                    val down = clipboardDown
                    clipboardDown = null
                    if (target != null && target == down && abs(y-clipDownY) <= touchSlop) {
                        tapFeedback()
                        when (target) {
                            "search" -> openSearch(true)
                            "close" -> listener?.onClipboardClose()
                            "current" -> listener?.onClipboardPaste()
                            else -> listener?.onClipboardItem(clipText(target))
                        }
                    }
                }
            }
            invalidate()
            return true
        }

        if (alternatePopup != null || cursorMode) {
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    if (cursorMode) handleCursorMove(x) else updateAlternateSelection(x, y)
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    if (cursorMode) {
                        clearModalGesture()
                        pressedKey = null
                        pressedRect = null
                        pressedPointerId = -1
                        invalidate()
                    } else {
                        commitAlternate(x, y)
                    }
                    activePointerId = -1
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    activePointerId = -1
                    clearModalGesture()
                    pressedKey = null
                    pressedRect = null
                    pressedPointerId = -1
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> return true
            }
        }

        if (event.actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
            if (adaptive && !privateField && pressedKey?.isLetterKey() == true) profile.overlap()
            resetGlide()
            val index = event.actionIndex
            val id = event.getPointerId(index)
            val hit = hitTest(event.getX(index), event.getY(index))
            if (hit != null) {
                // Commit the earlier thumb before the newer one can lift.
                if (pressedKey?.action == KeyAction.CHARACTER || pressedKey?.action == KeyAction.SPACE) {
                    val previous = event.findPointerIndex(pressedPointerId)
                    if (previous >= 0) finishPress(event.getX(previous), event.getY(previous))
                }
                // A rolling two-thumb sequence can leave only the second pointer down.
                // Resolve it before accepting the next tap, even if that tap lifts first.
                for (old in secondaryPresses.keys.toList()) {
                    val oldIndex = event.findPointerIndex(old)
                    if (oldIndex >= 0) finishSecondary(old, event.getX(oldIndex), event.getY(oldIndex))
                }
                secondaryPresses[id] = hitTest(event.getX(index), event.getY(index)) ?: hit
                invalidate()
                tapFeedback()
            }
            return true
        }
        if (event.actionMasked == MotionEvent.ACTION_POINTER_UP) {
            val index = event.actionIndex
            val id = event.getPointerId(index)
            if (id in secondaryPresses) {
                finishSecondary(id, event.getX(index), event.getY(index))
            } else if (id == pressedPointerId) {
                finishPress(event.getX(index), event.getY(index))
            }
            return true
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                pressedPointerId = event.getPointerId(0)
                longPressFired = false
                backspaceWordDeleted = false
                pressStartedOnBackspace = false
                resetGlide()
                rapid = adaptive && lastTap > 0L && event.eventTime - lastTap in 25L..145L
                lastTap = event.eventTime
                lastDownX = x
                lastDownY = y
                val topTarget = if (!voiceMode && !privateField && page == KeyboardPage.EMOJI &&
                    y < dimens.topBar*resources.displayMetrics.density) "emojiSearch" else topBarTarget(x, y)
                when {
                    topTarget != null -> {
                        pressedTopBar = topTarget
                        invalidate()
                        tapFeedback()
                    }
                    suggestionAt(x, y) >= 0 -> {
                        val index = suggestionAt(x, y)
                        pressedTopBar = "suggestion"
                        pressedSuggestionText = suggestions.getOrNull(index)
                        pressedSuggestionRect = suggestionRects.getOrNull(index)
                        invalidate()
                        tapFeedback()
                    }
                    undoAvailable && undoRect.contains(x, y) && suggestionRect.contains(x, y) -> {
                        pressedTopBar = "undo"
                        invalidate()
                        tapFeedback()
                    }
                    else -> {
                        val hit = hitTest(x, y)
                        if (hit != null) {
                            pressedKey = hit.first
                            pressedRect = hit.second
                            if (glideEnabled && !privateField && page == KeyboardPage.LETTERS && hit.first.isLetterKey()) {
                                glideStart = hit.first.output.first()
                                trace.add(Glide.Point(x, y))
                            }
                            pressStartedOnBackspace = hit.first.action == KeyAction.BACKSPACE
                            invalidate()
                            tapFeedback()
                            if (hit.first.action == KeyAction.BACKSPACE) {
                                handler.postDelayed({
                                    if (pressedKey?.action == KeyAction.BACKSPACE) {
                                        longPressFired = true
                                        longFeedback()
                                        listener?.onBackspace()
                                        repeatCount = 0
                                        handler.postDelayed(repeatRunnable, 155L)
                                    }
                                }, holdDelay)
                            } else {
                                scheduleLongPress(hit.first, hit.second)
                            }
                            invalidate()
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val travelX = x - lastDownX
                val travelY = y - lastDownY
                if (pressedKey?.action == KeyAction.SPACE && event.pointerCount == 1 &&
                    abs(travelX) >= min(16, cursorStep) * resources.displayMetrics.density && abs(travelX) > 2 * abs(travelY)) {
                    cancelPendingLongPress()
                    beginCursorMode()
                    handleCursorMove(x)
                    return true
                }
                if (glideStart != null && event.pointerCount == 1) {
                    val point = Glide.Point(x, y)
                    if (trace.size < 256 && point.distance(trace.last()) >= keyAreaWidth / 100f) trace.add(point)
                    if (gliding || hypot(travelX, travelY) > keyAreaWidth * .15f) {
                        if (!gliding) pressedKey?.let(::markReleased)
                        gliding = true
                        cancelPendingLongPress()
                        invalidate()
                        return true
                    }
                }
                if (!backspaceWordDeleted && pressStartedOnBackspace &&
                    travelX < -56f * resources.displayMetrics.density &&
                    abs(travelX) > 3f * abs(travelY)
                ) {
                    backspaceWordDeleted = true
                    longPressFired = true
                    handler.removeCallbacksAndMessages(null)
                    longFeedback()
                    listener?.onDeleteWord()
                    invalidate()
                    return true
                }
                if (longPressRunnable != null && alternatePopup == null && !cursorMode) {
                    val current = hitTest(x, y)?.first
                    if (current == null || current.stableId != pressedKey?.stableId) {
                        cancelPendingLongPress()
                    }
                }
                for (index in 0 until event.pointerCount) {
                    val id = event.getPointerId(index)
                    val main = id == pressedPointerId
                    if (!main && id !in secondaryPresses) continue
                    val hit = hitTest(event.getX(index), event.getY(index)) ?: continue
                    if (!main) secondaryPresses[id] = hit
                    else if (pressedKey?.stableId != hit.first.stableId) {
                        if (pressedKey?.action == KeyAction.BACKSPACE) handler.removeCallbacksAndMessages(null)
                        pressedKey = hit.first
                        pressedRect = hit.second
                        invalidate()
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                activePointerId = -1
                cancelPendingLongPress()
                val id = event.getPointerId(0)
                finishSecondary(id, x, y)
                if (pressedPointerId != -1) finishPress(x, y)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                activePointerId = -1
                handler.removeCallbacksAndMessages(null)
                clearModalGesture()
                pressedKey = null
                pressedRect = null
                pressedTopBar = null
                pressedPointerId = -1
                secondaryPresses.clear()
                pressedSuggestionText = null
                pressedSuggestionRect = null
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun finishSecondary(id: Int, x: Float, y: Float) {
        val down = secondaryPresses.remove(id) ?: return
        invalidate()
        val hit = hitTest(x, y) ?: return
        if (down.first == hit.first) learnLanding(hit.first, hit.second, x, y)
        markReleased(hit.first)
        recordTouch(hit.first, x, y)
        performKey(hit.first)
    }

    private fun finishPress(x: Float, y: Float) {
        handler.removeCallbacksAndMessages(null)
        cancelPendingLongPress()
        if (alternatePopup != null || cursorMode) {
            clearModalGesture()
            pressedKey = null
            pressedRect = null
            pressedPointerId = -1
            invalidate()
            return
        }
        val top = pressedTopBar
        pressedTopBar = null
        if (top != null) {
            invalidate()
            when {
                top == "emojiSearch" -> if (y < dimens.topBar*resources.displayMetrics.density) openSearch(false)
                top == "cancel" -> if (cancelRect.contains(x, y)) listener?.onCancelDictation()
                top == "mic" -> if (topBarTarget(x, y) == "mic") listener?.onMic()
                top == "gear" -> if (topBarTarget(x, y) == "gear") listener?.onSettings()
                top == "clip" -> if (topBarTarget(x, y) == "clip") listener?.onClipboardRequest()
                top == "undo" -> if (undoRect.contains(x, y)) listener?.onUndo()
                top == "suggestion" -> {
                    val rect = pressedSuggestionRect
                    val expanded = rect?.let { RectF(it).apply { inset(-4f * resources.displayMetrics.density, -4f * resources.displayMetrics.density) } }
                    val text = pressedSuggestionText
                    if (text != null && expanded != null && expanded.contains(x, y)) listener?.onSuggestion(text)
                }
            }
            pressedPointerId = -1
            pressedSuggestionText = null
            pressedSuggestionRect = null
            return
        }
        if (gliding) {
            finishGlide(x, y)
            resetGlide()
            pressedKey = null
            pressedRect = null
            pressedPointerId = -1
            invalidate()
            return
        }
        resetGlide()
        val downKey = pressedKey
        val rect = pressedRect
        pressedKey = null
        pressedRect = null
        pressedPointerId = -1
        pressedSuggestionText = null
        pressedSuggestionRect = null
        invalidate()
        if (downKey == null) return
        val landing = hitTest(lastDownX, lastDownY)
        val release = hitTest(x, y)?.first ?: downKey
        val releaseKey = if (landing != null && landing.first.isLetterKey() && release.isLetterKey() &&
            abs(x - lastDownX) < landing.second.width() * .38f &&
            abs(y - lastDownY) < landing.second.height() * .32f &&
            abs(lastDownX - landing.second.centerX()) < landing.second.width() * .34f &&
            abs(lastDownY - landing.second.centerY()) < landing.second.height() * .34f
        ) landing.first else release
        if (!longPressFired) {
            if (rect != null && downKey == releaseKey && abs(lastDownX - x) < rect.width() * .2f &&
                abs(lastDownY - y) < rect.height() * .2f) learnLanding(releaseKey, rect, lastDownX, lastDownY)
            recordTouch(releaseKey, x, y)
            markReleased(releaseKey)
            performClick()
            performKey(releaseKey)
        }
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    private fun Key.isLetterKey() = output.singleOrNull() in 'a'..'z'

    private fun recordTouch(key: Key, x: Float, y: Float) {
        if (!adaptive || privateField || page != KeyboardPage.LETTERS || !key.isLetterKey()) {
            traceWord.clear()
            return
        }
        val alternatives = mutableListOf<Pair<Char, Float>>()
        for ((other, r) in keyRects) {
            if (!other.isLetterKey() || other == key) continue
            val i = other.output[0] - 'a'
            val dx = (x - r.centerX()) / r.width() - offsetX[i]
            val dy = (y - r.centerY()) / r.height() - offsetY[i]
            val distance = dx*dx + dy*dy
            if (distance < .66f) alternatives.add(other.output[0] to (distance - .2f).coerceAtLeast(.08f))
        }
        traceWord.push(key.output[0], alternatives)
    }

    private fun learnLanding(key: Key, rect: RectF, x: Float, y: Float) {
        if (!adaptive || privateField || page != KeyboardPage.LETTERS || !key.isLetterKey()) return
        val i = key.output[0] - 'a'
        if (i !in offsetX.indices) return
        val dx = (x - rect.centerX()) / rect.width()
        val dy = (y - rect.centerY()) / rect.height()
        if (abs(dx) > .36f || abs(dy) > .36f) return
        offsetX[i] = (.84f * offsetX[i] + .16f * dx).coerceIn(-.18f, .18f)
        offsetY[i] = (.84f * offsetY[i] + .16f * dy).coerceIn(-.18f, .18f)
        // Seed nearby keys on the same thumb side with a smaller share of the offset.
        if (rapid || split) {
            val left = rect.centerX() < width / 2f
            for ((other, box) in keyRects) {
                if (!other.isLetterKey() || (box.centerX() < width/2f) != left) continue
                val j = other.output[0] - 'a'
                if (j !in offsetX.indices || j == i) continue
                offsetX[j] = (.975f * offsetX[j] + .025f * dx).coerceIn(-.18f, .18f)
                offsetY[j] = (.975f * offsetY[j] + .025f * dy).coerceIn(-.18f, .18f)
            }
        }
        profile.updated()
    }

    private fun hitTest(x: Float, y: Float): Pair<Key, RectF>? {
        val index = keyTouchRects.indexOfFirst { it.second.contains(x, y) }
        if (index < 0) return null
        val original = keyRects[index]
        if (!adaptive || privateField || page != KeyboardPage.LETTERS || !original.first.isLetterKey()) return original
        val base = original.second
        val w = base.width()
        val h = base.height()
        val bounds = keyTouchRects[index].second
        val horizontal = min(x - bounds.left, bounds.right - x) / w
        val vertical = min(y - bounds.top, bounds.bottom - y) / h
        if (min(horizontal, vertical) >= .16f) return original
        val letter = original.first.output[0]
        val i = letter - 'a'
        if (i !in offsetX.indices) return original
        var best = original
        var gain = 0f
        for (candidate in keyRects) {
            val (key, r) = candidate
            if (key == original.first || !key.isLetterKey()) continue
            val j = key.output[0] - 'a'
            if (j !in offsetX.indices) continue
            val sameRow = r.top == base.top
            val dx = (x - r.centerX()) / w
            val dy = (y - r.centerY()) / h
            if (abs(dx) > .83f || abs(dy) > .78f) continue
            val direction = if (sameRow) dx else dy
            val movement = if (sameRow) offsetX[i] + offsetX[j] else offsetY[i] + offsetY[j]
            val shift = movement * (if (direction > 0) .5f else -.5f)
            val prior = if (letter !in likelyLetters && key.output[0] in likelyLetters) (if (rapid) .145f else .11f) else 0f
            val distance = if (sameRow) horizontal else vertical + abs(dx - offsetX[j]) * .055f
            val score = (shift + prior).coerceAtMost(.16f) - distance
            if (score > gain) {
                gain = score
                best = candidate
            }
        }
        return best
    }

    private fun performKey(key: Key) {
        if (key.action != KeyAction.SHIFT) lastShiftTapTime = 0L
        when (key.action) {
            KeyAction.CHARACTER -> {
                var text = key.output
                if (page == KeyboardPage.LETTERS && shift != ShiftState.OFF) {
                    text = text.uppercase()
                }
                listener?.onText(text)
                if (shift == ShiftState.ON) {
                    shift = ShiftState.OFF
                    keysChanged()
                }
            }
            KeyAction.SHIFT -> {
                val now = SystemClock.uptimeMillis()
                val doubleTap = lastShiftTapTime != 0L && now - lastShiftTapTime < 350L
                shift = when {
                    shift == ShiftState.CAPS -> ShiftState.OFF
                    doubleTap -> ShiftState.CAPS
                    shift == ShiftState.ON -> ShiftState.OFF
                    else -> ShiftState.ON
                }
                lastShiftTapTime = now
                keysChanged()
            }
            KeyAction.BACKSPACE -> listener?.onBackspace()
            KeyAction.ENTER -> listener?.onEnter()
            KeyAction.SPACE -> listener?.onSpace()
            KeyAction.SYMBOLS -> if (!numericOnly) setPage(if (page == KeyboardPage.SYMBOLS) KeyboardPage.MORE_SYMBOLS else KeyboardPage.SYMBOLS)
            KeyAction.LETTERS -> if (!numericOnly || page == KeyboardPage.NUMBER) {
                setNumericOnly(false)
                setPage(KeyboardPage.LETTERS)
            }
            KeyAction.EMOJI -> if (!numericOnly) setPage(KeyboardPage.EMOJI)
            KeyAction.MIC -> listener?.onMic()
            KeyAction.SETTINGS -> listener?.onSettings()
            KeyAction.NONE -> Unit
        }
    }

    fun debugKeyMap(): String {
        layoutGeometry(width, height)
        val sb = StringBuilder()
        sb.append("{\"width\":").append(width).append(",\"height\":").append(height)
        sb.append(",\"topBarMic\":").append(rectJson(micRect))
        sb.append(",\"gear\":").append(rectJson(gearRect))
        sb.append(",\"clip\":").append(rectJson(clipRect))
        sb.append(",\"suggestions\":[")
        for (i in suggestionRects.indices) {
            if (i > 0) sb.append(',')
            sb.append("{\"label\":\"").append(escape(suggestions.getOrElse(i) { "" })).append("\",")
            sb.append("\"x\":").append(suggestionRects[i].left.toInt()).append(",\"y\":").append(suggestionRects[i].top.toInt())
                .append(",\"w\":").append(suggestionRects[i].width().toInt()).append(",\"h\":").append(suggestionRects[i].height().toInt()).append('}')
        }
        sb.append(']')
        if (clipboardMode) {
            sb.append(",\"clipboard\":{")
            var firstClip = true
            for ((name, rect) in clipboardRects) {
                if (!firstClip) sb.append(',')
                firstClip = false
                val visible = RectF(rect).apply { if (name != "close") offset(0f, -clipScroll) }
                sb.append('"').append(name).append("\":").append(rectJson(visible))
            }
            sb.append('}')
        }
        sb.append(",\"suggestion\":").append(rectJson(suggestionRect))
        sb.append(",\"undo\":").append(rectJson(undoRect))
        sb.append(",\"cancel\":").append(rectJson(cancelRect))
        sb.append(",\"voiceMic\":").append(rectJson(micRect))
        sb.append(",\"keys\":[")
        var first = true
        for ((key, rect) in keyRects) {
            if (!first) sb.append(',')
            first = false
            sb.append("{\"id\":\"").append(escape(key.stableId)).append("\",\"label\":\"")
                .append(escape(KeyboardLayouts.displayLabel(key, page, shift))).append("\",\"action\":\"")
                .append(key.action.name).append("\",\"x\":").append(rect.left.toInt())
                .append(",\"y\":").append(rect.top.toInt())
                .append(",\"w\":").append(rect.width().toInt())
                .append(",\"h\":").append(rect.height().toInt())
                .append(",\"numberRow\":").append(key.numberRow)
                .append(",\"alternates\":[").append(alternatesFor(key).joinToString(",") { "\"${escape(it)}\"" }).append("]")
                .append('}')
        }
        sb.append("]")
        sb.append(",\"popup\":")
        if (alternatePopup == null) {
            sb.append("null")
        } else {
            sb.append("{\"selected\":").append(alternateSelected)
            sb.append(",\"bounds\":").append(rectJson(popupBounds))
            sb.append(",\"cells\":[")
            for (i in popupCells.indices) {
                if (i > 0) sb.append(',')
                val label = alternatePopup?.getOrElse(i) { "" } ?: ""
                sb.append("{\"label\":\"").append(escape(label)).append("\",")
                sb.append(rectJson(popupCells[i]).trimStart('{'))
            }
            sb.append("]}")
        }
        sb.append('}')
        return sb.toString()
    }

    fun debugState(): String {
        return "{\"voiceMode\":$voiceMode,\"recording\":$recording,\"processing\":$processing," +
            "\"clipboardMode\":$clipboardMode,\"suggestions\":${suggestions.size},\"micEnabled\":$micEnabled,\"page\":\"${page.name}\",\"shift\":\"${shift.name}\"," +
            "\"width\":$width,\"height\":$height,\"bottomInset\":$bottomInset,\"numberRow\":$numberRow," +
            "\"alternatePopup\":${alternatePopup != null},\"alternateSelected\":$alternateSelected,\"cursorMode\":$cursorMode," +
            "\"viewAccent\":\"#${String.format("%06X", 0xFFFFFF and palette.accent)}\"," +
            "\"viewBackground\":\"#${String.format("%06X", 0xFFFFFF and palette.background)}\"," +
            "\"viewNumberRow\":$numberRow,\"numericOnly\":$numericOnly,\"status\":\"${escape(statusText)}\"}"
    }

    fun keyRectFor(label: String): RectF? {
        layoutGeometry(width, height)
        for ((key, rect) in keyRects) {
            if (KeyboardLayouts.displayLabel(key, page, shift) == label) return rect
        }
        return null
    }

    fun micRectForDebug(): RectF = RectF(micRect)

    private fun rectJson(rect: RectF): String =
        "{\"x\":${rect.left.toInt()},\"y\":${rect.top.toInt()},\"w\":${rect.width().toInt()},\"h\":${rect.height().toInt()}}"

    private fun escape(value: String): String = value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")

    override fun onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null)
        finishTyping()
        forgetPresses()
        if (Build.VERSION.SDK_INT >= 29) layer?.forget()
        super.onDetachedFromWindow()
    }
}
