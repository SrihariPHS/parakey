package com.parakey.keyboard.keyboard

import android.content.Context
import com.parakey.keyboard.SettingsStore
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.media.AudioManager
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
    private var geometryDirty = true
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
    private var soundEvents = 0
    private val suggestionRects = mutableListOf<RectF>()

    private val amplitudes = FloatArray(28)
    private var amplitudeIndex = 0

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
        split = settings.layoutMode == 1
        widthPercent = if (settings.layoutMode == 2 || split) 100 else settings.widthPercent
        alignment = settings.alignment
        setPalette(KeyboardTheme.palette(context, settings.theme, settings.accent))
        val compact = settings.compactKeys
        setDimens(KeyboardDimens(
            row = (if (landscape) (if (compact) 34f else 40f) else (if (compact) 44f else 52f)) *
                settings.heightPercent / 100f,
            topBar = if (landscape) 40f else 50f,
            gap = (settings.spacing - if (landscape) 1 else 0).coerceAtLeast(1).toFloat(),
            letterSize = if (landscape) 18f else 22f,
            specialSize = if (landscape) 11f else 12.5f,
            keyRadius = if (settings.roundedKeys) settings.curve.toFloat() else 4f,
        ))
        setNumberRow(settings.numberRowEnabled)
    }

    fun setPalette(next: KeyboardPalette) {
        palette = next
        invalidate()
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
        this.phone = phone
        this.shortcut = shortcut
        this.enterLabel = enterLabel
        if (privateField) {
            closeSearch()
            if (page == KeyboardPage.EMOJI) setPage(KeyboardPage.LETTERS)
            lifted = null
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
        soundEvents = 0
    }

    fun feedbackCounters(): Pair<Int, Int> = hapticEvents to soundEvents

    fun setDimens(next: KeyboardDimens) {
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
        invalidate()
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
        geometryDirty = true
        recording = false
        processing = false
        statusText = "Preparing model…"
        invalidate()
    }

    fun hideVoiceMode() {
        voiceMode = false
        geometryDirty = true
        recording = false
        processing = false
        invalidate()
    }

    fun isVoiceMode(): Boolean = voiceMode

    private var swipeChoices = false
    fun hasSwipeChoices() = swipeChoices
    private val releaseColors = android.animation.ArgbEvaluator()
    private var lifted: Key? = null
    private var liftedAt = 0L
    fun showUndo(available: Boolean) {
        swipeChoices = false
        undoAvailable = available
        geometryDirty = true
        invalidate()
    }

    fun addAmplitude(level: Float) {
        amplitudes[amplitudeIndex] = level.coerceIn(0f, 1f)
        amplitudeIndex = (amplitudeIndex + 1) % amplitudes.size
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
        suggestionRects.clear()
        geometryDirty = true
        invalidate()
    }

    fun setClipboardData(items: List<String>, preview: String, sensitive: Boolean = false) {
        if (items == clipboardItems && preview == clipboardPreview && sensitive == sensitiveClip) return
        clipboardDown = null
        sensitiveClip = sensitive
        clipboardItems = items
        search?.update(items)
        clipboardPreview = preview
        clipScroll = 0f
        geometryDirty = true
        if (clipboardMode) invalidate()
    }

    fun showClipboardMode() {
        clipScroll = 0f
        clipboardMode = true
        voiceMode = false
        geometryDirty = true
        recording = false
        processing = false
        invalidate()
    }

    fun hideClipboardMode() {
        closeSearch()
        clipboardMode = false
        geometryDirty = true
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
        val content = (top + 4f * density + rowUnits * row + (spec.rows.size - 1) * gap + bottomPad + bottomInset).toInt()
        val screen = resources.displayMetrics
        val cap = (screen.heightPixels * if (screen.widthPixels > screen.heightPixels) .64f else .56f).toInt()
        return min(content, cap)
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
        val unitHeight = ((availableHeight - (rowCount - 1) * gap) / rowUnits).coerceAtLeast(1f)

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
            y += rowHeight + gap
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

    // Rasterise the blur once per key shape. A software mask also works on older GPUs.
    private val shadows = object : android.util.LruCache<Triple<Int, Int, Float>, Bitmap>(1024 * 1024) {
        override fun sizeOf(key: Triple<Int, Int, Float>, value: Bitmap) = value.allocationByteCount
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val darkBase get() = Color.red(palette.background) < 128

    private fun drawSurface(canvas: Canvas, r: RectF, radius: Float, color: Int, pressed: Boolean) {
        val d = resources.displayMetrics.density
        val accent = color == palette.accent || color == palette.accentPressed
        if (!pressed && palette.background != Color.BLACK) {
            val w = kotlin.math.ceil(r.width()).toInt().coerceAtLeast(1)
            val h = kotlin.math.ceil(r.height()).toInt().coerceAtLeast(1)
            val shape = Triple(w, h, radius)
            val pad = kotlin.math.ceil(7*d).toInt()
            val mask = shadows.get(shape) ?: Bitmap.createBitmap(w+2*pad, h+2*pad, Bitmap.Config.ALPHA_8).also {
                val blur = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    maskFilter = BlurMaskFilter(3*d, BlurMaskFilter.Blur.NORMAL)
                }
                Canvas(it).drawRoundRect(pad.toFloat(), pad.toFloat(), (pad+w).toFloat(), (pad+h).toFloat(),
                    radius, radius, blur)
                shadows.put(shape, it)
            }
            shadowPaint.color = palette.shadow
            canvas.drawBitmap(mask, r.left-pad, r.top-pad+1.25f*d, shadowPaint)
        }
        paint.style = Paint.Style.FILL
        paint.color = if (accent || pressed) color else colorWithAlpha(color, if (darkBase) 195 else 208)
        canvas.drawRoundRect(r, radius, radius, paint)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return
        if (geometryDirty) layoutGeometry(width, height)
        canvas.drawColor(palette.background)
        when {
            clipboardMode && search == null -> drawClipboardPanel(canvas)
            else -> drawKeyboard(canvas)
        }
    }

    private fun drawKeyboard(canvas: Canvas) {
        textPaint.isFakeBoldText = false
        val panel = search
        val d = resources.displayMetrics.density
        when {
            panel != null -> panel.draw(canvas, palette, width, dimens.topBar*d, d)
            voiceMode -> drawVoiceBar(canvas)
            page == KeyboardPage.EMOJI && !privateField -> {
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.color = palette.accent
                textPaint.textSize = 15*d
                canvas.drawText("Search emoji", width/2f, (dimens.topBar*d-textPaint.ascent()-textPaint.descent())/2, textPaint)
            }
            else -> drawTopBar(canvas)
        }
        val density = resources.displayMetrics.density
        val radius = dimens.keyRadius * density

        val fade = 1f - (SystemClock.uptimeMillis() - liftedAt) / 82f
        if (fade <= 0f) lifted = null else if (lifted != null) postInvalidateOnAnimation()
        for ((key, rect) in keyRects) {
            val pressed = pressedKey?.stableId == key.stableId || secondaryPresses.values.any { it.first == key }
            val bg = when {
                key.accent -> if (pressed) palette.accentPressed else palette.accent
                pressed -> if (key.special) palette.specialPressed else palette.keyPressed
                key.special -> palette.special
                else -> palette.key
            }
            val fill = if (key == lifted && !pressed && fade > 0f) {
                releaseColors.evaluate(fade, bg, palette.keyPressed) as Int
            } else bg
            drawSurface(canvas, rect, radius, fill, pressed)

            val actionLabel = key.action == KeyAction.ENTER && enterLabel.isNotEmpty()
            val label = when {
                actionLabel -> enterLabel
                key.action == KeyAction.SPACE -> "space"
                else -> KeyboardLayouts.displayLabel(key, page, shift)
            }
            if (key.icon != KeyIcon.NONE && !actionLabel) {
                val iconColor = when {
                    key.accent -> palette.onAccent
                    key.action == KeyAction.SHIFT && shift != ShiftState.OFF -> palette.accent
                    else -> palette.text
                }
                val drawnIcon = if (key.action == KeyAction.SHIFT && shift == ShiftState.CAPS) KeyIcon.CAPS else key.icon
                drawIcon(canvas, drawnIcon, rect.centerX(), rect.centerY(), min(rect.width(), rect.height()) * 0.46f, iconColor)
            } else if (label.isNotEmpty()) {
                textPaint.color = if (key.accent) palette.onAccent else palette.text
                textPaint.typeface = if (key.special) Typeface.create("sans-serif-medium", Typeface.NORMAL) else Typeface.create("sans-serif", Typeface.NORMAL)
                textPaint.textSize = when {
                    page == KeyboardPage.EMOJI -> dimens.emojiSize * density
                    key.action == KeyAction.SPACE -> 13f * density
                    page == KeyboardPage.NUMBER && key.action == KeyAction.CHARACTER -> 30f * density
                    key.special -> dimens.specialSize * density
                    else -> dimens.letterSize * density
                }
                textPaint.isFakeBoldText = false
                textPaint.textSize = min(textPaint.textSize, rect.height() * .76f)
                if (actionLabel) textPaint.textSize *= min(1f, (rect.width() - 5*density) / textPaint.measureText(label))
                textPaint.textAlign = Paint.Align.CENTER
                if (key.action == KeyAction.SPACE) textPaint.color = palette.hint
                val baseline = rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
                canvas.drawText(label, rect.centerX(), baseline, textPaint)
            }
        }

        if (gliding) {
            paint.color = colorWithAlpha(palette.accent, 160)
            paint.strokeWidth = 5 * density
            for (i in 1 until trace.size) {
                val a = trace[i-1]
                val b = trace[i]
                canvas.drawLine(a.x, a.y, b.x, b.y, paint)
            }
        } else if (alternatePopup != null) {
            drawAlternatePopup(canvas)
        } else {
            drawKeyPreview(canvas)
        }
        if (cursorMode) drawCursorHint(canvas)
    }

    private fun drawTopBar(canvas: Canvas) {
        val density = resources.displayMetrics.density
        val radius = dimens.suggestionHeight * density / 2f
        paint.color = colorWithAlpha(palette.suggestionBg, 142)
        paint.style = Paint.Style.FILL
        if (suggestionRects.isEmpty()) canvas.drawRoundRect(suggestionRect, radius, radius, paint)

        if (suggestionRects.isNotEmpty() && (!undoAvailable || swipeChoices)) {
            for (i in suggestionRects.indices) {
                val rect = suggestionRects[i]
                paint.color = colorWithAlpha(palette.hint, 62)
                paint.style = Paint.Style.FILL
                if (i > 0) canvas.drawRect(rect.left-3*density, rect.top+6*density, rect.left-2*density, rect.bottom-6*density, paint)
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.color = palette.text
                textPaint.textSize = 14f * density
                textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                val label = TextUtils.ellipsize(suggestions[i], textPaint, rect.width() - 8f * density, TextUtils.TruncateAt.END).toString()
                canvas.drawText(label, rect.centerX(), rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint)
            }
        } else {
            textPaint.textAlign = Paint.Align.LEFT
            textPaint.textSize = 12.5f * density
            textPaint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            textPaint.color = palette.suggestionText
            val left = suggestionRect.left + 14f * density
            val right = if (undoAvailable) undoRect.left - 4f * density else suggestionRect.right - 8f * density
            val avail = (right - left).coerceAtLeast(0f)
            val shown = TextUtils.ellipsize(statusText, textPaint, avail, TextUtils.TruncateAt.END).toString()
            val baseline = suggestionRect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(shown, left, baseline, textPaint)
        }

        if (undoAvailable) {
            val undoBg = RectF(undoRect)
            paint.color = colorWithAlpha(palette.accent, 28)
            canvas.drawRoundRect(undoBg, undoBg.height() / 2f, undoBg.height() / 2f, paint)
            textPaint.textAlign = Paint.Align.CENTER
            textPaint.color = palette.accent
            textPaint.textSize = 11f * density
            textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            canvas.drawText("UNDO", undoBg.centerX(), undoBg.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint)
        }

        paint.color = if (micEnabled) palette.accent else palette.special
        canvas.drawCircle(micRect.centerX(), micRect.centerY(), micRect.width() / 2f, paint)
        drawIcon(
            canvas,
            KeyIcon.MIC,
            micRect.centerX(),
            micRect.centerY(),
            micRect.width() * 0.56f,
            if (micEnabled) palette.onAccent else palette.hint,
        )
        if (!micEnabled) {
            paint.color = palette.hint
            paint.strokeWidth = 2f * density
            paint.style = Paint.Style.STROKE
            canvas.drawLine(
                micRect.left + micRect.width() * 0.2f,
                micRect.bottom - micRect.height() * 0.2f,
                micRect.right - micRect.width() * 0.2f,
                micRect.top + micRect.height() * 0.2f,
                paint,
            )
        }

        if (!privateField) drawIcon(canvas, KeyIcon.CLIP, clipRect.centerX(), clipRect.centerY(), clipRect.width() * 0.52f, palette.hint)
        drawIcon(canvas, KeyIcon.GEAR, gearRect.centerX(), gearRect.centerY(), gearRect.width() * 0.52f, palette.hint)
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
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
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
            drawSurface(canvas, rect, 16*d, color, name == clipboardDown)
            var left = rect.left + 14*d
            if (current) {
                drawIcon(canvas, KeyIcon.CLIP, left+8*d, rect.centerY(), 19*d, palette.accent)
                left += 29*d
            }
            textPaint.typeface = Typeface.create(if (current) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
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

    private fun drawKeyPreview(canvas: Canvas) {
        val key = pressedKey ?: return
        val rect = pressedRect ?: return
        if (privateField || voiceMode || page == KeyboardPage.NUMBER || key.action != KeyAction.CHARACTER || key.special || page == KeyboardPage.EMOJI) return
        if (!previews) return
        val density = resources.displayMetrics.density
        val radius = 8f * density
        val previewW = max(rect.width(), 42f * density)
        val previewH = min(46f * density, rect.top - 5f * density)
        val cx = rect.centerX().coerceIn(previewW/2, max(previewW/2, width - previewW/2))
        val top = (rect.top - previewH - 5f * density).coerceAtLeast(0f)
        val preview = RectF(cx - previewW / 2f, top, cx + previewW / 2f, top + previewH)
        // Clear obscured labels as a unit to keep letters from peeking around the popup.
        if (top < suggestionRect.bottom) {
            paint.style = Paint.Style.FILL
            paint.color = palette.background
            if (suggestionRects.isEmpty() && RectF.intersects(preview, suggestionRect)) {
                canvas.drawRect(suggestionRect, paint)
            }
            for (slot in suggestionRects) {
                if (RectF.intersects(preview, slot)) canvas.drawRect(slot, paint)
            }
            for (target in listOf(micRect, gearRect, clipRect)) {
                if (RectF.intersects(preview, target)) canvas.drawRect(target, paint)
            }
        }
        paint.color = palette.shadow
        paint.style = Paint.Style.FILL
        canvas.drawRoundRect(
            preview.left,
            preview.top + 3f * density,
            preview.right,
            preview.bottom + 3f * density,
            radius,
            radius,
            paint,
        )
        paint.color = palette.key
        canvas.drawRoundRect(preview, radius, radius, paint)
        textPaint.color = palette.text
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 26f * density
        textPaint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textPaint.isFakeBoldText = false
        val label = KeyboardLayouts.displayLabel(key, page, shift)
        canvas.drawText(label, preview.centerX(), preview.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint)
    }

    private fun drawVoiceBar(canvas: Canvas) {
        val d = resources.displayMetrics.density
        val y = micRect.centerY()
        val x = cancelRect.centerX()
        paint.style = Paint.Style.FILL
        paint.color = palette.special
        canvas.drawCircle(x, y, 17*d, paint)
        paint.color = palette.text
        paint.strokeWidth = 2*d
        canvas.drawLine(x-5*d, y-5*d, x+5*d, y+5*d, paint)
        canvas.drawLine(x-5*d, y+5*d, x+5*d, y-5*d, paint)
        textPaint.textSize = 14*d
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = palette.text
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val left = cancelRect.right + 8*d
        val room = (micRect.left - left - 16*d).coerceAtLeast(0f)
        val label = TextUtils.ellipsize(statusText, textPaint, room, TextUtils.TruncateAt.END).toString()
        canvas.drawText(label, left, y-(textPaint.ascent()+textPaint.descent())/2, textPaint)
        paint.color = palette.accent
        if (recording) {
            val start = left + textPaint.measureText(label) + 14*d
            val count = ((micRect.left - start - 10*d)/(5*d)).toInt().coerceIn(0, amplitudes.size)
            paint.strokeWidth = 3*d
            for (i in 0 until count) {
                val level = amplitudes[(amplitudeIndex + amplitudes.size - count + i) % amplitudes.size]
                val h = (1 + 11*level)*d
                canvas.drawLine(start+i*5*d, y-h, start+i*5*d, y+h, paint)
            }
            canvas.drawCircle(micRect.centerX(), y, micRect.width()/2, paint)
            paint.color = palette.onAccent
            val cx = micRect.centerX()
            canvas.drawRoundRect(cx-6*d, y-6*d, cx+6*d, y+6*d, 2*d, 2*d, paint)
        } else if (processing) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3*d
            val cx = micRect.centerX()
            canvas.drawArc(cx-10*d, y-10*d, cx+10*d, y+10*d,
                (SystemClock.uptimeMillis() % 1000) * .36f, 250f, false, paint)
            paint.style = Paint.Style.FILL
            postInvalidateDelayed(40)
        }
    }

    private fun drawIcon(canvas: Canvas, icon: KeyIcon, cx: Float, cy: Float, size: Float, color: Int) {
        val density = resources.displayMetrics.density
        paint.color = color
        paint.strokeWidth = max(1.6f * density, size * 0.075f)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        when (icon) {
            KeyIcon.NONE -> Unit
            KeyIcon.SHIFT, KeyIcon.CAPS -> {
                paint.style = if (icon == KeyIcon.CAPS) Paint.Style.FILL_AND_STROKE else Paint.Style.FILL
                path.reset()
                path.moveTo(cx, cy - size * 0.48f)
                path.lineTo(cx + size * 0.48f, cy + size * 0.02f)
                path.lineTo(cx + size * 0.19f, cy + size * 0.02f)
                path.lineTo(cx + size * 0.19f, cy + size * 0.46f)
                path.lineTo(cx - size * 0.19f, cy + size * 0.46f)
                path.lineTo(cx - size * 0.19f, cy + size * 0.02f)
                path.lineTo(cx - size * 0.48f, cy + size * 0.02f)
                path.close()
                canvas.drawPath(path, paint)
                if (icon == KeyIcon.CAPS) {
                    paint.style = Paint.Style.STROKE
                    canvas.drawLine(cx - size * 0.36f, cy + size * 0.62f, cx + size * 0.36f, cy + size * 0.62f, paint)
                }
            }
            KeyIcon.BACKSPACE -> {
                path.reset()
                path.moveTo(cx + size * 0.42f, cy - size * 0.36f)
                path.lineTo(cx - size * 0.08f, cy - size * 0.36f)
                path.lineTo(cx - size * 0.5f, cy)
                path.lineTo(cx - size * 0.08f, cy + size * 0.36f)
                path.lineTo(cx + size * 0.42f, cy + size * 0.36f)
                canvas.drawPath(path, paint)
                canvas.drawLine(cx + size * 0.02f, cy - size * 0.16f, cx + size * 0.24f, cy + size * 0.16f, paint)
                canvas.drawLine(cx + size * 0.24f, cy - size * 0.16f, cx + size * 0.02f, cy + size * 0.16f, paint)
            }
            KeyIcon.ENTER -> {
                path.reset()
                path.moveTo(cx + size * 0.4f, cy - size * 0.34f)
                path.lineTo(cx + size * 0.4f, cy + size * 0.2f)
                path.lineTo(cx - size * 0.32f, cy + size * 0.2f)
                canvas.drawPath(path, paint)
                path.reset()
                path.moveTo(cx - size * 0.02f, cy - size * 0.1f)
                path.lineTo(cx - size * 0.36f, cy + size * 0.2f)
                path.lineTo(cx - size * 0.02f, cy + size * 0.5f)
                canvas.drawPath(path, paint)
            }
            KeyIcon.MIC -> {
                val capsule = RectF(
                    cx - size * 0.18f,
                    cy - size * 0.46f,
                    cx + size * 0.18f,
                    cy + size * 0.12f,
                )
                paint.style = Paint.Style.FILL
                canvas.drawRoundRect(capsule, size * 0.18f, size * 0.18f, paint)
                paint.style = Paint.Style.STROKE
                val arc = RectF(
                    cx - size * 0.38f,
                    cy - size * 0.18f,
                    cx + size * 0.38f,
                    cy + size * 0.34f,
                )
                canvas.drawArc(arc, 0f, 180f, false, paint)
                canvas.drawLine(cx, cy + size * 0.34f, cx, cy + size * 0.52f, paint)
                canvas.drawLine(cx - size * 0.22f, cy + size * 0.52f, cx + size * 0.22f, cy + size * 0.52f, paint)
            }
            KeyIcon.GEAR -> {
                path.reset()
                // Six broad teeth with a hollow centre, distinct from a brightness control.
                for (tooth in 0 until 6) {
                    for (point in 0 until 4) {
                        val degrees = tooth * 60 + when (point) {
                            0 -> -16
                            1 -> -10
                            2 -> 10
                            else -> 16
                        }
                        val a = Math.toRadians(degrees.toDouble())
                        val radius = size * if (point in 1..2) .53f else .39f
                        val x = cx + radius * kotlin.math.sin(a).toFloat()
                        val y = cy + radius * kotlin.math.cos(a).toFloat()
                        if (tooth == 0 && point == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                }
                path.close()
                canvas.drawPath(path, paint)
                canvas.drawCircle(cx, cy, size * .15f, paint)
            }
            KeyIcon.CLIP -> {
                val board = RectF(cx - size * 0.3f, cy - size * 0.36f, cx + size * 0.3f, cy + size * 0.42f)
                paint.style = Paint.Style.STROKE
                canvas.drawRoundRect(board, size * 0.1f, size * 0.1f, paint)
                paint.style = Paint.Style.FILL
                canvas.drawRoundRect(
                    RectF(cx - size * 0.14f, cy - size * 0.46f, cx + size * 0.14f, cy - size * 0.3f),
                    size * 0.06f,
                    size * 0.06f,
                    paint,
                )
                paint.style = Paint.Style.STROKE
                canvas.drawLine(cx - size * 0.14f, cy - size * 0.02f, cx + size * 0.14f, cy - size * 0.02f, paint)
                canvas.drawLine(cx - size * 0.14f, cy + size * 0.16f, cx + size * 0.08f, cy + size * 0.16f, paint)
            }
            KeyIcon.EMOJI -> {
                canvas.drawCircle(cx, cy, size * 0.46f, paint)
                paint.style = Paint.Style.FILL
                canvas.drawCircle(cx - size * 0.16f, cy - size * 0.12f, size * 0.06f, paint)
                canvas.drawCircle(cx + size * 0.16f, cy - size * 0.12f, size * 0.06f, paint)
                paint.style = Paint.Style.STROKE
                val smile = RectF(cx - size * 0.22f, cy - size * 0.04f, cx + size * 0.22f, cy + size * 0.3f)
                canvas.drawArc(smile, 10f, 160f, false, paint)
            }
        }
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
    }

    private fun topBarTarget(x: Float, y: Float): String? {
        if (voiceMode) return when {
            cancelRect.contains(x, y) -> "cancel"
            recording && x >= micRect.left - 6 * resources.displayMetrics.density && y < 2 * micRect.centerY() -> "mic"
            else -> null
        }
        if (y >= micRect.centerY() * 2) return null
        val slop = 8f * resources.displayMetrics.density
        val candidates = listOf(
            "mic" to micRect,
            "gear" to gearRect,
            "clip" to clipRect,
        )
        var best: String? = null
        var bestDistance = Float.MAX_VALUE
        for ((name, rect) in candidates) {
            if (name == "clip" && privateField || name == "mic" && !micEnabled) continue
            val expanded = RectF(rect)
            expanded.inset(-slop, -slop)
            if (!expanded.contains(x, y)) continue
            val dx = x - rect.centerX()
            val dy = y - rect.centerY()
            val distance = hypot(dx, dy)
            if (distance < bestDistance) {
                bestDistance = distance
                best = name
            }
        }
        return best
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

    private fun playKeySound() {
        try {
            val manager = context.getSystemService(AudioManager::class.java) ?: return
            if (manager.getStreamVolume(AudioManager.STREAM_SYSTEM) <= 0) return
            manager.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, 0.65f)
            soundEvents++
        } catch (_: Throwable) {
            // Sound effects are best-effort; a silent device must never crash typing.
        }
    }

    private fun drawAlternatePopup(canvas: Canvas) {
        val options = alternatePopup ?: return
        if (popupCells.isEmpty()) return
        val density = resources.displayMetrics.density
        val radius = 11f * density
        paint.style = Paint.Style.FILL
        paint.color = palette.shadow
        canvas.drawRoundRect(
            popupBounds.left,
            popupBounds.top + 3f * density,
            popupBounds.right,
            popupBounds.bottom + 3f * density,
            radius,
            radius,
            paint,
        )
        paint.color = colorWithAlpha(palette.suggestionBg, 142)
        canvas.drawRoundRect(popupBounds, radius, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f * density
        paint.color = palette.border
        canvas.drawRoundRect(popupBounds, radius, radius, paint)
        paint.style = Paint.Style.FILL
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 21f * density
        textPaint.typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textPaint.isFakeBoldText = false
        for (i in popupCells.indices) {
            val cell = popupCells[i]
            if (i == alternateSelected) {
                paint.color = palette.accent
                canvas.drawRoundRect(cell, 8f * density, 8f * density, paint)
            }
            textPaint.color = if (i == alternateSelected) palette.onAccent else palette.text
            val label = options.getOrElse(i) { "" }
            canvas.drawText(
                label,
                cell.centerX(),
                cell.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f,
                textPaint,
            )
        }
    }

    private fun drawCursorHint(canvas: Canvas) {
        val spaceRect = keyRects.firstOrNull { it.first.action == KeyAction.SPACE }?.second ?: return
        val density = resources.displayMetrics.density
        val label = "←  slide to move cursor  →"
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 11f * density
        textPaint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textPaint.isFakeBoldText = false
        val widthPx = textPaint.measureText(label) + 28f * density
        val heightPx = 30f * density
        val left = (spaceRect.centerX() - widthPx / 2f).coerceIn(8f * density, max(8f * density, width - widthPx - 8f * density))
        var top = spaceRect.top - heightPx - 8f * density
        if (top < 2f * density) top = spaceRect.bottom + 6f * density
        val rect = RectF(left, top, left + widthPx, top + heightPx)
        paint.style = Paint.Style.FILL
        paint.color = palette.accent
        canvas.drawRoundRect(rect, heightPx / 2f, heightPx / 2f, paint)
        textPaint.color = palette.onAccent
        canvas.drawText(label, rect.centerX(), rect.centerY() - (textPaint.descent() + textPaint.ascent()) / 2f, textPaint)
    }

    private fun resetGlide() {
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
            geometryDirty = true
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
        if (geometryDirty) layoutGeometry(width, height)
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
                        tapFeedback()
                    }
                    suggestionRects.indexOfFirst {
                        RectF(it).apply { inset(-4f * resources.displayMetrics.density, -4f * resources.displayMetrics.density) }.contains(x, y)
                    } >= 0 -> {
                        val index = suggestionRects.indexOfFirst {
                            RectF(it).apply { inset(-4f * resources.displayMetrics.density, -4f * resources.displayMetrics.density) }.contains(x, y)
                        }
                        pressedTopBar = "suggestion"
                        pressedSuggestionText = suggestions.getOrNull(index)
                        pressedSuggestionRect = suggestionRects.getOrNull(index)
                        tapFeedback()
                    }
                    undoAvailable && undoRect.contains(x, y) && suggestionRect.contains(x, y) -> {
                        pressedTopBar = "undo"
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
                val ids = ArrayList<Int>()
                if (pressedPointerId >= 0) ids.add(pressedPointerId)
                ids.addAll(secondaryPresses.keys)
                for (id in ids) {
                    val index = event.findPointerIndex(id)
                    if (index < 0) continue
                    val hit = hitTest(event.getX(index), event.getY(index))
                    if (id == pressedPointerId) {
                        if (hit != null && pressedKey?.stableId != hit.first.stableId) {
                            if (pressedKey?.action == KeyAction.BACKSPACE) handler.removeCallbacksAndMessages(null)
                            pressedKey = hit.first
                            pressedRect = hit.second
                            invalidate()
                        }
                    } else if (hit != null) {
                        secondaryPresses[id] = hit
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
            if (!privateField && releaseKey.isLetterKey() && android.animation.ValueAnimator.areAnimatorsEnabled()) {
                lifted = releaseKey
                liftedAt = SystemClock.uptimeMillis()
            }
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
                    invalidate()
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
                invalidate()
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
        super.onDetachedFromWindow()
    }
}
