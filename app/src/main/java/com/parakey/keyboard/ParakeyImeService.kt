package com.parakey.keyboard

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.content.res.Configuration
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.Toast
import com.parakey.keyboard.keyboard.KeyboardPage
import com.parakey.keyboard.keyboard.KeyboardTheme
import com.parakey.keyboard.keyboard.KeyboardView
import com.parakey.keyboard.keyboard.ShiftState
import com.parakey.keyboard.text.SuggestionEngine
import com.parakey.keyboard.text.TextPostProcessor
import com.parakey.keyboard.voice.AudioRecorder
import com.parakey.keyboard.voice.ModelRepository
import com.parakey.keyboard.voice.ParakeetEngine
import com.parakey.keyboard.voice.Transcription
import com.parakey.keyboard.voice.WavReader
import java.io.File
import java.util.concurrent.Executors

class ParakeyImeService : InputMethodService(), KeyboardView.Listener {

    companion object {
        private const val CONTEXT_LENGTH = 96

        @Volatile
        var instance: ParakeyImeService? = null
            private set
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val predictions = Executors.newSingleThreadExecutor { r ->
        Thread(r, "parakey-predictions").apply { priority = Thread.NORM_PRIORITY - 1 }
    }
    private var currentContext: String? = null
    private var currentRanking = emptyList<String>()
    @Volatile private var predictionRequest = 0L

    /** What surrounds the cursor. Reading it is a round trip to the app being typed in, so each key reads once. */
    private class EditorRead(val before: String, val selected: Boolean, val insideWord: Boolean, val cursor: Int) {
        val editingExisting get() = selected || insideWord
    }
    private var lastRead: EditorRead? = null

    private fun readEditor(): EditorRead {
        val ic = currentInputConnection ?: return EditorRead("", selected = true, insideWord = false, cursor = -1)
        if (Build.VERSION.SDK_INT >= 31) {
            val near = ic.getSurroundingText(CONTEXT_LENGTH, 1, 0)
            if (near != null) {
                val start = minOf(near.selectionStart, near.selectionEnd).coerceIn(0, near.text.length)
                val end = maxOf(near.selectionStart, near.selectionEnd).coerceIn(start, near.text.length)
                return EditorRead(near.text.substring(0, start), start != end,
                    near.text.getOrNull(end)?.isLetterOrDigit() == true,
                    if (near.offset < 0) -1 else near.offset + end)
            }
        }
        return EditorRead(ic.getTextBeforeCursor(CONTEXT_LENGTH, 0)?.toString().orEmpty(),
            !ic.getSelectedText(0).isNullOrEmpty(),
            ic.getTextAfterCursor(1, 0)?.firstOrNull()?.isLetterOrDigit() == true, -1)
    }

    /** Bring shift and suggestions up to date after the text changed. */
    private fun refreshAfterEdit() {
        val now = readEditor()
        refreshShift(now)
        refreshSuggestions(now)
    }

    private fun forgetContext() {
        predictionRequest++
        currentContext = null
        currentRanking = emptyList()
    }

    // Serve the phrase table immediately. Publish neural results only into the same active context.
    private fun ranking(previous: String): List<String> {
        if (previous == currentContext) return currentRanking
        val request = ++predictionRequest
        currentContext = previous
        currentRanking = SuggestionEngine.ranked(previous, emptyList())
        if (previous.isNotEmpty() && !predictions.isShutdown &&
            getSystemService(android.os.PowerManager::class.java)?.isPowerSaveMode != true) {
            predictions.execute {
                if (request != predictionRequest) return@execute
                val result = SuggestionEngine.ranked(previous)
                mainHandler.post {
                    if (request == predictionRequest && currentRanking != result) {
                        currentRanking = result
                        refreshSuggestions(lastRead ?: return@post)
                    }
                }
            }
        }
        return currentRanking
    }

    private val captureWorker = Executors.newSingleThreadExecutor()
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "parakey-worker").apply { priority = Thread.NORM_PRIORITY }
    }

    private lateinit var host: com.parakey.keyboard.keyboard.KeyboardHost
    private lateinit var keyboardView: KeyboardView
    private lateinit var settings: SettingsStore
    private val memory by lazy { TypingMemory(this) }

    fun resetLearning() {
        memory.clear()
        if (::keyboardView.isInitialized) keyboardView.resetCalibration()
        else com.parakey.keyboard.keyboard.TouchProfile(this).reset()
    }
    private lateinit var modelRepository: ModelRepository

    private val engine: ParakeetEngine by lazy { ParakeetEngine.get(this) }

    private var recorder: AudioRecorder? = null
    private var dictationActive = false
    private var transcribing = false
    @Volatile private var generation = 0
    private var passwordField = false
    private var numericField = false
    private var languageId = 0
    private var languageLoad: java.util.concurrent.Future<com.parakey.keyboard.text.CompanionLanguage>? = null
    private val language get() = languageLoad?.get()
    private enum class Style { DEFAULT, CHAT, MAIL, NOTES, CODE }
    private var style = Style.DEFAULT

    private fun configureEditor(info: EditorInfo?) {
        style = if (info == null || !settings.appAware || passwordField || numericField) Style.DEFAULT
        else when (info.packageName) {
            "com.whatsapp", "org.telegram.messenger", "com.google.android.apps.messaging", "com.discord" -> Style.CHAT
            "com.google.android.gm", "com.microsoft.office.outlook" -> Style.MAIL
            "com.google.android.keep", "md.obsidian", "com.samsung.android.app.notes" -> Style.NOTES
            "com.termux", "com.foxdebug.acodefree", "com.foxdebug.acode", "com.rhmsoft.code" -> Style.CODE
            else -> Style.DEFAULT
        }
        autoCorrectAllowed = info != null && allowsAutoCorrect(info) && style != Style.CODE
        val id = settings.language
        if (id == 0) languageLoad = null
        else if (autoCorrectAllowed && (languageLoad == null || languageId != id)) {
            languageId = id
            languageLoad = predictions.submit(java.util.concurrent.Callable {
                com.parakey.keyboard.text.CompanionLanguage(this, id).also {
                    mainHandler.post { if (instance === this) refreshOpenedField() }
                }
            })
        }
    }

    private var autoCorrectAllowed = true
    private data class DeletedWord(val removed: String, val left: String, val right: String)
    private var deletedByVoice: DeletedWord? = null
    private var lastInsertedText: String? = null
    private var lastInsertedLength = 0
    private var lastCorrectionApplied: String? = null
    private var lastCorrectionRestore: String? = null
    private var correctionsApplied = 0
    private var suggestionsCommitted = 0

    private var audioManager: AudioManager? = null
    private var focusRequest: AudioFocusRequest? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        settings = SettingsStore(this)
        modelRepository = ModelRepository(this)
        if (modelRepository.isInstalled()) {
            engine.preload()
        }
        // Reading the dictionary takes longer than drawing the keyboard, so the keys don't wait for it.
        SuggestionEngine.preload(this) { mainHandler.post { if (instance === this) refreshOpenedField() } }
    }

    private fun refreshOpenedField() {
        if (!::keyboardView.isInitialized) return
        lastRead = null
        if (SuggestionEngine.isReady && languageLoad?.isDone != false) refreshSuggestions()
    }

    override fun onDestroy() {
        cancelDictation()
        if (::keyboardView.isInitialized) {
            keyboardView.finishTyping()
            onClipboardClose()
        }
        forgetContext()
        predictions.shutdown()
        captureWorker.shutdown()
        worker.shutdown()
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        host = com.parakey.keyboard.keyboard.KeyboardHost(this)
        keyboardView = host.keys
        keyboardView.listener = this
        applyAppearance()
        keyboardView.setOnApplyWindowInsetsListener { _, insets ->
            val bottom = if (Build.VERSION.SDK_INT >= 30) {
                insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            } else {
                @Suppress("DEPRECATION")
                insets.systemWindowInsetBottom
            }
            keyboardView.setBottomInset(bottom)
            if (Build.VERSION.SDK_INT >= 30) {
                val cutout = insets.getInsets(WindowInsets.Type.displayCutout())
                host.setSideInsets(cutout.left, cutout.right)
            }
            insets
        }
        if (Build.VERSION.SDK_INT >= 30) window?.window?.let {
            // Colour the strip beside a sideways camera cutout instead of leaving a gap there.
            it.attributes = it.attributes.apply {
                layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        return host
    }

    override fun onComputeInsets(outInsets: Insets) {
        super.onComputeInsets(outInsets)
        if (!::host.isInitialized || !host.floating || !host.isLaidOut) return
        outInsets.contentTopInsets = host.rootView.height
        outInsets.visibleTopInsets = host.rootView.height
        outInsets.touchableInsets = Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(host.windowBounds())
    }

    override fun onStartInput(info: EditorInfo?, restarting: Boolean) {
        super.onStartInput(info, restarting)
        lastRead = null
        if (!restarting) {
            cancelDictation()
            if (::keyboardView.isInitialized) keyboardView.finishTyping()
            forgetContext()
        }
        passwordField = info != null && isPasswordField(info)
        numericField = info != null && isNumericField(info)
        configureEditor(info)
        applyAppearance()
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        if (!::keyboardView.isInitialized) return
        if (!restarting || info?.let(::isPasswordField) == true) hideUndo()
        passwordField = info != null && isPasswordField(info)
        numericField = info != null && isNumericField(info)
        configureEditor(info)
        applyAppearance()
        onClipboardClose()
        if (numericField) {
            cancelDictation()
            keyboardView.setMicEnabled(false, "Number pad")
            keyboardView.setStatus(if (passwordField) "PIN" else "Number pad")
            keyboardView.setSuggestions(emptyList())
        } else if (passwordField) {
            cancelDictation()
            keyboardView.setMicEnabled(false)
            keyboardView.setStatus("Voice typing is off in password fields")
        } else {
            keyboardView.setMicEnabled(true)
            if (!keyboardView.isVoiceMode()) keyboardView.setStatus("Tap the mic and speak")
        }
        keyboardView.showUndo(false)
        keyboardView.setShiftState(initialShift(info))
        refreshOpenedField()
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        // Usually this only reports back the key that was just handled.
        val seen = lastRead
        if (seen != null && !seen.selected && newSelStart == newSelEnd && newSelEnd == seen.cursor) return
        val now = readEditor()
        if (!dictationActive) refreshShift(now)
        if (SuggestionEngine.isReady) refreshSuggestions(now)
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        if (::keyboardView.isInitialized) {
            keyboardView.finishTyping()
            onClipboardClose()
        }
        cancelDictation()
        forgetContext()
        super.onFinishInputView(finishingInput)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyAppearance()
    }

    override fun onWindowHidden() {
        cancelDictation()
        forgetContext()
        super.onWindowHidden()
    }

    private fun wordBeforeCursor(): String {
        val before = currentInputConnection?.getTextBeforeCursor(64, 0)?.toString().orEmpty()
        return SuggestionEngine.currentWord(before)
    }

    private fun canRemember() = !passwordField &&
        (currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING == 0

    private fun vocabulary(): Set<String> {
        val kept = if (canRemember()) memory.protectedWords() else emptySet()
        return if (kept.isEmpty()) settings.personalWords else settings.personalWords + kept
    }

    private fun identifier(before: String): Boolean {
        val token = before.takeLastWhile { !it.isWhitespace() }
        return token.any { it in "@:/_0123456789" } || '.' in token.dropLast(1)
    }

    private fun correctAtBoundary(separator: String, now: EditorRead): Boolean {
        val ic = currentInputConnection ?: return false
        SuggestionEngine.initialize(this)
        val before = now.before
        val word = SuggestionEngine.currentWord(before)
        if (word.isEmpty() || language?.protects(word) == true || identifier(before) || now.insideWord) return false
        val previous = SuggestionEngine.context(before)
        val replacement = SuggestionEngine.correct(word, vocabulary(), allowTwoEdit = true,
            context = previous, ranking = ranking(previous), level = if (style == Style.CHAT) 0 else settings.correctionLevel,
            expandShortcuts = settings.expandShortcuts) ?: return false
        val corrected = if (!settings.autoCapitalizeEnabled && word.first().isLowerCase())
            replacement.replaceFirstChar { it.lowercaseChar() } else replacement
        if (corrected == word) return false
        return replaceSuffix(ic, word, corrected + separator, word + separator, "Auto-corrected")
    }

    private fun replaceSuffix(ic: InputConnection, word: String, applied: String, restore: String, label: String): Boolean {
        if (!ic.getSelectedText(0).isNullOrEmpty() || ic.getTextBeforeCursor(word.length, 0)?.toString() != word) return false
        ic.beginBatchEdit()
        try {
            if (!ic.deleteSurroundingText(word.length, 0)) return false
            if (!ic.commitText(applied, 1)) {
                ic.commitText(word, 1)
                return false
            }
        } finally {
            ic.endBatchEdit()
        }
        lastCorrectionApplied = applied
        lastCorrectionRestore = restore
        correctionsApplied++
        keyboardView.showUndo(true)
        keyboardView.setStatus(label)
        refreshAfterEdit()
        return true
    }

    private fun remember(before: String, word: String) {
        if (canRemember() && autoCorrectAllowed && settings.learnPhrases &&
            !identifier(before)) {
            memory.record(SuggestionEngine.context(before), word)
        }
    }

    private var revision: SuggestionEngine.Revision? = null

    private fun refreshSuggestions(read: EditorRead? = null) {
        revision = null
        lastRead = null
        if (!::keyboardView.isInitialized) return
        keyboardView.showAlternatives = settings.suggestionsEnabled && autoCorrectAllowed
        keyboardView.glideEnabled = settings.glideTyping && autoCorrectAllowed && !passwordField && !numericField
        val adaptive = settings.adaptiveTouch && canRemember()
        keyboardView.glideVocabulary = emptySet()
        keyboardView.glidePredictions = emptyList()
        if ((!settings.suggestionsEnabled && !adaptive && !keyboardView.glideEnabled) || !autoCorrectAllowed || passwordField || numericField || keyboardView.isNumericOnly()) {
            forgetContext()
            keyboardView.setTypingContext(false, "", emptyList())
            keyboardView.setSuggestions(emptyList())
            return
        }
        SuggestionEngine.initialize(this)
        val now = read ?: readEditor()
        lastRead = now
        val before = now.before
        if (identifier(before) || now.editingExisting) {
            if (keyboardView.hasSwipeChoices()) hideUndo()
            forgetContext()
            keyboardView.setTypingContext(false, "", emptyList())
            keyboardView.setSuggestions(emptyList())
            return
        }
        val word = SuggestionEngine.currentWord(before)
        if (keyboardView.hasSwipeChoices() && lastInsertedText?.let { before.endsWith(it) } != true) hideUndo()
        val previous = SuggestionEngine.context(before)
        val personal = vocabulary()
        val preferred = if (canRemember()) memory.following(previous) else emptyList()
        keyboardView.glideVocabulary = personal
        val ranking = ranking(previous)
        keyboardView.glidePredictions = preferred + SuggestionEngine.nextWords(previous, ranking = ranking)
        val suggestions = SuggestionEngine.suggestions(word, previous, personal, preferred, ranking).toMutableList()
        val mixed = language?.candidates(word).orEmpty()
        if (style == Style.CHAT) {
            val symbol = when (word.lowercase()) {
                "love" -> "❤️"
                "lol", "haha" -> "😂"
                "thanks" -> "🙏"
                "happy" -> "😊"
                "birthday" -> "🎂"
                "nice", "great" -> "👍"
                else -> null
            }
            if (symbol != null) suggestions.add(0, symbol)
        }
        if (mixed.isNotEmpty()) {
            val next = mixed.firstOrNull { !it.equals(word, true) }
            if (language?.protects(word) == true && !SuggestionEngine.isKnown(word, personal)) {
                suggestions.clear()
                suggestions.addAll(mixed.filter { !it.equals(word, true) })
            } else if (next != null && next !in suggestions) suggestions.add(minOf(1, suggestions.size), next)
        }
        val spatial = if (adaptive) keyboardView.touchSuggestion(word) else null
        if (spatial != null && personal.none { it.equals(word, true) }) {
            suggestions.remove(spatial)
            suggestions.add(0, spatial)
        }
        if (canRemember() && word.length >= 2 && language?.protects(word) != true && !SuggestionEngine.isKnown(word, personal) && suggestions.size < 3) {
            val addChip = "＋ $word"
            if (!suggestions.contains(addChip)) suggestions.add(addChip)
        }
        if (settings.suggestionsEnabled && settings.correctionLevel > 0 && language == null &&
            !keyboardView.hasSwipeChoices() && word.length >= 2) {
            revision = SuggestionEngine.revision(before, personal)
            revision?.let { suggestions.add(0, it.replacement) }
        }
        keyboardView.setTypingContext(adaptive, word, suggestions)
        keyboardView.setSuggestions(if (settings.suggestionsEnabled) suggestions.take(3) else emptyList())
    }

    override fun onSuggestion(text: String) {
        if (text.isBlank() || !autoCorrectAllowed || readEditor().editingExisting) return
        if (text.startsWith("＋ ")) {
            val word = text.removePrefix("＋ ").trim()
            if (word.isNotEmpty()) {
                settings.addPersonalWord(word)
                toast("Added \"$word\" to your dictionary")
                refreshSuggestions()
            }
            return
        }
        val ic = currentInputConnection ?: return
        if (hasEmoji(text)) {
            if (ic.getTextBeforeCursor(1, 0)?.lastOrNull()?.isLetterOrDigit() == true) onText(" ")
            return onText(text)
        }
        val edit = revision
        if (keyboardView.hasSwipeChoices() && lastInsertedText?.let {
                ic.getTextBeforeCursor(it.length, 0)?.toString() == it } != true) return hideUndo()
        hideUndo()
        if (edit != null && text == edit.replacement) {
            replaceSuffix(ic, edit.original, "$text ", edit.original, "Phrase updated")
            return
        }
        val word = wordBeforeCursor()
        val before = ic.getTextBeforeCursor(96, 0)?.toString().orEmpty().dropLast(word.length)
        ic.beginBatchEdit()
        try {
            if (word.isNotEmpty() && !ic.deleteSurroundingText(word.length, 0)) return
            if (!ic.commitText("$text ", 1)) {
                if (word.isNotEmpty()) ic.commitText(word, 1)
                return
            }
            remember(before, text)
        } finally {
            ic.endBatchEdit()
        }
        suggestionsCommitted++
        refreshAfterEdit()
    }

    override fun onFinishInput() {
        super.onFinishInput()
        deletedByVoice = null
        forgetContext()
        cancelDictation()
        if (::keyboardView.isInitialized) {
            keyboardView.setNumericOnly(false)
            numericField = false
            keyboardView.hideVoiceMode()
            onClipboardClose()
            keyboardView.showUndo(false)
            keyboardView.setSuggestions(emptyList())
        }
        lastInsertedText = null
        lastInsertedLength = 0
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onGlide(word: String) {
        if (passwordField || numericField || !autoCorrectAllowed) return
        val ic = currentInputConnection ?: return
        hideUndo()
        val insertion = TextPostProcessor.prependSpaceIfNeeded(ic.getTextBeforeCursor(1, 0), word)
        val prior = ic.getTextBeforeCursor(96, 0)?.toString().orEmpty()
        if (ic.commitText(insertion, 1)) {
            remember(prior.trimEnd() + " ", word)
            lastInsertedText = insertion
            lastInsertedLength = insertion.length
            keyboardView.setStatus(word)
            keyboardView.showUndo(true)
        }
        refreshAfterEdit()
    }

    private fun hasEmoji(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val c = text.codePointAt(i)
            if (c >= 0x1F000 || c == 0x2764) return true
            i += Character.charCount(c)
        }
        return false
    }

    override fun onText(text: String) {
        if (text.isEmpty()) return
        hideUndo()
        val ic = currentInputConnection
        var completed: String? = null
        if (ic != null && autoCorrectAllowed && text.length == 1 && text[0] in ".,!?") {
            val now = readEditor()
            if (!now.selected) {
                val spaced = now.before.endsWith(' ')
                if (spaced) ic.deleteSurroundingText(1, 0)
                // A space already completed this word, so avoid a duplicate count or correction.
                if (!spaced) {
                    if (settings.autocorrectEnabled && correctAtBoundary(text, now)) return
                    if (settings.learnPhrases && canRemember()) completed = now.before
                }
            }
        }
        var output = text
        if (settings.smartPunctuation && autoCorrectAllowed && !passwordField && text == "\"") {
            val before = ic?.getTextBeforeCursor(1, 0)?.toString().orEmpty()
            val openers = " \n\r\t([{<\u2013\u2014/"
            output = if (before.isEmpty() || before.last() in openers) "\u201C" else "\u201D"
        }
        if (ic?.commitText(output, 1) == true && completed != null) {
            remember(completed, SuggestionEngine.currentWord(completed))
        }
        if (canRemember() && (keyboardView.currentPage() == KeyboardPage.EMOJI || hasEmoji(text))) {
            settings.addEmojiRecent(text)
            keyboardView.setEmojiRecents(if (passwordField) emptyList() else settings.emojiRecents)
        }
        refreshAfterEdit()
    }

    override fun onAlternate(text: String) {
        if (text.isEmpty()) return
        hideUndo()
        currentInputConnection?.commitText(text, 1)
        refreshAfterEdit()
    }

    override fun onDeleteWord() {
        val ic = currentInputConnection ?: return
        hideUndo()
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            refreshAfterEdit()
            return
        }
        val before = ic.getTextBeforeCursor(256, 0)?.toString().orEmpty()
        val match = Regex("[\\p{L}\\p{N}'’]+\\s*$").find(before)
        if (match == null) return onBackspace()
        ic.deleteSurroundingText(match.value.length, 0)
        refreshAfterEdit()
    }

    override fun onCursorMove(direction: Int) {
        val ic = currentInputConnection ?: return
        val keyCode = if (direction < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    override fun onBackspace() {
        val ic = currentInputConnection ?: return
        val corrected = lastCorrectionApplied
        if (corrected != null && ic.getSelectedText(0).isNullOrEmpty() &&
            ic.getTextBeforeCursor(corrected.length, 0)?.toString() == corrected) {
            return onUndo()
        }
        hideUndo()
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
        } else {
            if (!ic.deleteSurroundingTextInCodePoints(1, 0)) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
        refreshAfterEdit()
    }

    override fun onEnter() {
        val ic = currentInputConnection ?: return
        hideUndo()
        val info = currentInputEditorInfo
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnterAction = (info?.imeOptions ?: 0) and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        if (info?.actionLabel != null && !noEnterAction) {
            ic.performEditorAction(info.actionId)
        } else if (action > EditorInfo.IME_ACTION_NONE && !noEnterAction) {
            if (!ic.performEditorAction(action)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        } else if (numericField || info?.inputType == InputType.TYPE_NULL) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        } else {
            val line = ic.getTextBeforeCursor(256, 0)?.toString().orEmpty().substringAfterLast('\n')
            val prefix = when (style) {
                Style.CODE -> line.takeWhile { it == ' ' || it == '\t' } +
                    if (line.trimEnd().endsWith('{')) "    " else ""
                Style.NOTES -> Regex("""^( *)(?:[-*•] )(?=\S)""").find(line)?.value.orEmpty()
                else -> ""
            }
            ic.commitText("\n$prefix", 1)
        }
        refreshAfterEdit()
    }

    override fun onSpace() {
        hideUndo()
        val ic = currentInputConnection ?: return
        val now = readEditor()
        if (now.selected) {
            ic.commitText(" ", 1)
            refreshAfterEdit()
            return
        }
        if (settings.autocorrectEnabled && autoCorrectAllowed && correctAtBoundary(" ", now)) return
        val before = now.before
        if (autoCorrectAllowed && before.endsWith(' ')) {
            val beforeSpace = before.getOrNull(before.length - 2)
            if (beforeSpace != null && (beforeSpace.isLetterOrDigit() || beforeSpace in ",;:")) {
                ic.deleteSurroundingText(1, 0)
                ic.commitText(". ", 1)
                refreshAfterEdit()
                return
            }
        }
        val learn = autoCorrectAllowed && canRemember() && settings.learnPhrases
        if (ic.commitText(" ", 1) && learn) remember(before, SuggestionEngine.currentWord(before))
        refreshAfterEdit()
    }

    override fun onMic() {
        toggleDictation()
    }

    override fun onSettings() {
        openParakey()
    }

    override fun onUndo() {
        deletedByVoice?.let { undo ->
            val ic = currentInputConnection
            if (!passwordField && !numericField && ic != null && ic.getSelectedText(0).isNullOrEmpty() &&
                ic.getTextBeforeCursor(48, 0)?.toString() == undo.left &&
                ic.getTextAfterCursor(32, 0)?.toString() == undo.right) {
                ic.commitText(undo.removed, 1)
            } else toast("Text moved. Undo cancelled.")
            hideUndo()
            refreshAfterEdit()
            return
        }
        val corrected = lastCorrectionApplied
        val restoreText = lastCorrectionRestore
        if (corrected != null && restoreText != null) {
            val ic = currentInputConnection
            if (ic != null) {
                val before = ic.getTextBeforeCursor(corrected.length, 0)?.toString()
                if (before == corrected && ic.getSelectedText(0).isNullOrEmpty()) {
                    ic.deleteSurroundingText(corrected.length, 0)
                    if (ic.commitText(restoreText, 1) && canRemember() && autoCorrectAllowed) {
                        memory.reject(restoreText.dropLast(1))
                    }
                    toast("Correction undone")
                } else {
                    toast("Can't undo — the text moved")
                }
            }
            lastCorrectionApplied = null
            lastCorrectionRestore = null
            hideUndo()
            refreshAfterEdit()
            return
        }
        val text = lastInsertedText ?: return
        val ic = currentInputConnection
        if (ic == null) {
            lastInsertedText = null
            keyboardView.showUndo(false)
            return
        }
        val before = ic.getTextBeforeCursor(lastInsertedLength, 0)?.toString()
        if (before == text && ic.getSelectedText(0).isNullOrEmpty()) {
            ic.deleteSurroundingText(lastInsertedLength, 0)
            toast("Insertion undone")
        } else {
            toast("Can't undo — the text moved")
        }
        lastInsertedText = null
        lastInsertedLength = 0
        lastCorrectionApplied = null
        lastCorrectionRestore = null
        keyboardView.showUndo(false)
        keyboardView.setStatus("Tap the mic and speak")
        refreshAfterEdit()
    }

    override fun onCancelDictation() {
        cancelDictation()
    }

    private val clipboardChanged = ClipboardManager.OnPrimaryClipChangedListener {
        if (::keyboardView.isInitialized && keyboardView.isClipboardMode()) refreshClipboardPanel()
    }

    override fun onClipboardRequest() {
        if (!::keyboardView.isInitialized) return
        if (passwordField || keyboardView.isClipboardMode()) return
        if (dictationActive || transcribing) cancelDictation()
        refreshClipboardPanel()
        keyboardView.showClipboardMode()
        getSystemService(ClipboardManager::class.java)?.addPrimaryClipChangedListener(clipboardChanged)
    }

    private fun currentClip() = runCatching {
        getSystemService(ClipboardManager::class.java)?.primaryClip
    }.getOrNull()

    private fun ClipData.sensitive() =
        description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true

    private fun ClipData.plainText() = if (itemCount == 0) "" else getItemAt(0).text?.toString().orEmpty()

    private fun refreshClipboardPanel() {
        if (!::keyboardView.isInitialized || passwordField) return
        val clip = currentClip()
        val sensitive = clip?.sensitive() == true
        val current = if (sensitive) "" else clip?.plainText().orEmpty()
        val items = if (settings.keepClips && canRemember()) settings.clips() else emptyList()
        keyboardView.setClipboardData(
            items = items.map { it.text }.filter { it != current },
            preview = current,
            sensitive = sensitive,
        )
    }

    override fun onClipboardPaste() {
        val clip = currentClip()
        val text = clip?.plainText().orEmpty()
        if (text.isEmpty()) return toast("No text to paste")
        paste(text, clip?.sensitive() == false)
    }

    override fun onClipboardItem(text: String) = paste(text, true)

    private fun paste(text: String, remember: Boolean) {
        if (passwordField || text.isEmpty()) return
        hideUndo()
        if (currentInputConnection?.commitText(text, 1) != true) return toast("Could not paste")
        if (remember && canRemember()) settings.addClipboardHistory(text)
        onClipboardClose()
        refreshAfterEdit()
    }

    override fun onClipboardClose() {
        getSystemService(ClipboardManager::class.java)?.removePrimaryClipChangedListener(clipboardChanged)
        keyboardView.hideClipboardMode()
    }

    private fun hideUndo() {
        deletedByVoice = null
        if (!::keyboardView.isInitialized) return
        lastCorrectionApplied = null
        lastCorrectionRestore = null
        lastInsertedText = null
        lastInsertedLength = 0
        keyboardView.showUndo(false)
        if (!keyboardView.isVoiceMode()) {
            keyboardView.setStatus(
                when {
                    numericField && passwordField -> "PIN"
                    numericField -> "Number pad"
                    passwordField -> "Voice typing is off in password fields"
                    else -> "Tap the mic and speak"
                },
            )
        }
    }

    private fun allowsAutoCorrect(info: EditorInfo): Boolean {
        val type = info.inputType
        if (isPasswordField(info)) return false
        if (type and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0) return false
        val variation = type and InputType.TYPE_MASK_VARIATION
        return when (type and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation != InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS &&
                variation != InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS &&
                variation != InputType.TYPE_TEXT_VARIATION_URI &&
                variation != InputType.TYPE_TEXT_VARIATION_FILTER
            else -> false
        }
    }

    private fun isNumericField(info: EditorInfo): Boolean {
        return when (info.inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE -> true
            else -> false
        }
    }

    private fun isPasswordField(info: EditorInfo): Boolean {
        val inputType = info.inputType
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private fun initialShift(info: EditorInfo?): ShiftState {
        if (info == null || style == Style.CODE || !settings.autoCapitalizeEnabled) return ShiftState.OFF
        val caps = currentInputConnection?.getCursorCapsMode(info.inputType) ?: 0
        return if (caps != 0) ShiftState.ON else ShiftState.OFF
    }

    private fun refreshShift(now: EditorRead) {
        if (!::keyboardView.isInitialized) return
        if (!settings.autoCapitalizeEnabled || style == Style.CODE) {
            // An explicit caps-lock is still the user's choice; only ordinary
            // auto-shift is disabled by this setting.
            if (keyboardView.shiftState() != ShiftState.CAPS) {
                keyboardView.setShiftState(ShiftState.OFF)
            }
            return
        }
        if (keyboardView.shiftState() == ShiftState.CAPS) return
        val info = currentInputEditorInfo ?: return
        // The same rule the editor applies, on the text already read. Ask it only when that text can't settle it.
        val caps = if (now.before.isBlank()) currentInputConnection?.getCursorCapsMode(info.inputType) ?: 0
            else TextUtils.getCapsMode(now.before, now.before.length, info.inputType)
        keyboardView.setShiftState(if (caps != 0) ShiftState.ON else ShiftState.OFF)
    }

    private fun toggleDictation() {
        if (passwordField) {
            toast("Voice typing is off in password fields")
            return
        }
        if (numericField) {
            toast("Voice typing is off in number fields")
            return
        }
        if (transcribing) {
            toast("Still transcribing…")
            return
        }
        if (dictationActive) {
            stopDictation()
            return
        }
        if (!hasMicrophonePermission()) {
            toast("Allow the microphone in Parakey to use voice typing")
            openParakey()
            return
        }
        if (!modelRepository.isInstalled()) {
            toast("Install the Parakeet speech model first")
            openParakey()
            return
        }
        dictationActive = true
        generation++
        keyboardView.showVoiceMode()
        hideUndo()
        engine.preload()
        startRecorder()
    }

    private fun startRecorder() {
        if (!dictationActive) return
        keyboardView.setStatus("Starting microphone…")
        requestAudioFocus()
        val session = generation
        val newRecorder = AudioRecorder(
            silenceStop = settings.silenceStop,
            onAmplitude = { level -> mainHandler.post { if (generation == session && dictationActive) keyboardView.addAmplitude(level) } },
            onError = { message ->
                mainHandler.post {
                    if (generation == session && dictationActive) failDictation(message)
                }
            },
            onAutoStop = {
                mainHandler.post {
                    if (generation == session && dictationActive) stopDictation()
                }
            },
        )
        recorder = newRecorder
        // Serialize open/stop/release independently of inference, including rapid cancel + retry.
        captureWorker.execute {
            if (session != generation) return@execute
            if (newRecorder.start()) {
                mainHandler.post {
                    if (session == generation && dictationActive) {
                        keyboardView.setRecording(true)
                        keyboardView.setStatus("Listening…")
                    }
                }
            }
        }
    }

    private fun stopDictation() {
        if (!dictationActive) return
        val current = recorder ?: run {
            failDictation("The microphone could not start.")
            return
        }
        dictationActive = false
        transcribing = true
        recorder = null
        abandonAudioFocus()
        keyboardView.setRecording(false)
        keyboardView.setProcessing(true)
        keyboardView.setStatus("Transcribing…")
        val currentGeneration = generation
        captureWorker.execute capture@{
            val recording = current.stop()
            if (recording == null || recording.samples.size < 1_600 || recording.durationMs < 250) {
                mainHandler.post {
                    if (currentGeneration == generation) failDictation("Didn't catch that — try again.")
                }
                return@capture
            }
            mainHandler.post {
                if (currentGeneration == generation) decode(recording.samples, currentGeneration)
            }
        }
    }

    private fun decode(samples: FloatArray, currentGeneration: Int) {
        worker.execute {
            try {
                if (currentGeneration != generation) return@execute
                if (!engine.awaitReady(60_000)) error(engine.lastError() ?: "Speech model unavailable")
                if (currentGeneration != generation) return@execute
                val transcription = engine.transcribe(samples)
                mainHandler.post {
                    if (currentGeneration == generation) finishDictation(transcription)
                }
            } catch (t: Throwable) {
                mainHandler.post {
                    if (currentGeneration == generation) failDictation(t.message ?: "Transcription failed.")
                }
            }
        }
    }

    private fun deleteSpokenWord() {
        val ic = currentInputConnection ?: return
        if (!ic.getSelectedText(0).isNullOrEmpty()) return failDictation("Deselect text first")
        val before = ic.getTextBeforeCursor(256, 0)?.toString().orEmpty()
        if (ic.getTextAfterCursor(1, 0)?.firstOrNull()?.isLetterOrDigit() == true) return failDictation("Move to the end of a word first")
        val match = Regex("""[\p{L}\p{M}\p{N}'’]+[.,?!]*\s*$""").find(before)
        if (match == null || (match.range.first == 0 && before.length == 256) ||
            !ic.deleteSurroundingText(match.value.length, 0)) return failDictation("No word to delete")
        hideUndo()
        deletedByVoice = DeletedWord(match.value, before.take(match.range.first).takeLast(48),
            ic.getTextAfterCursor(32, 0)?.toString().orEmpty())
        keyboardView.hideVoiceMode()
        keyboardView.setStatus("Word deleted")
        keyboardView.showUndo(true)
        refreshAfterEdit()
    }

    internal fun finishDictation(transcription: Transcription) {
        transcribing = false
        if (!::keyboardView.isInitialized) return
        keyboardView.setProcessing(false)
        keyboardView.setSuggestions(emptyList())
        if (passwordField || numericField) return cancelDictation()
        val command = transcription.text.trim().trimEnd('.', '!', '?').lowercase()
        if (settings.voiceEdits && command == "delete last word") return deleteSpokenWord()
        val text = when {
            settings.voiceEdits && command == "new paragraph" -> "\n\n"
            settings.voiceEdits && command == "new line" -> "\n"
            style == Style.CODE -> transcription.text.trim()
            else -> TextPostProcessor.dictation(transcription.text, settings.spokenPunctuation,
                settings.cleanFillers, settings.formatVoice || style == Style.MAIL, settings.personalWords, settings.voiceAliases,
                settings.grammar)
        }
        if (text.isEmpty()) {
            failDictation("Didn't catch that — try again.")
            return
        }
        val ic = currentInputConnection
        if (ic == null) {
            keyboardView.hideVoiceMode()
            keyboardView.setStatus("Tap the mic and speak")
            return
        }
        val insertion = TextPostProcessor.prependSpaceIfNeeded(ic.getTextBeforeCursor(1, 0), text)
        if (!ic.commitText(insertion, 1)) return failDictation("Could not insert dictation")
        lastInsertedText = insertion
        lastInsertedLength = insertion.length
        lastCorrectionApplied = null
        lastCorrectionRestore = null
        keyboardView.hideVoiceMode()
        keyboardView.setStatus("Dictation inserted")
        keyboardView.showUndo(true)
        refreshAfterEdit()
    }

    private fun failDictation(message: String) {
        transcribing = false
        dictationActive = false
        recorder?.let { active -> captureWorker.execute { active.cancel() } }
        recorder = null
        abandonAudioFocus()
        if (!::keyboardView.isInitialized) return
        keyboardView.setRecording(false)
        keyboardView.setProcessing(false)
        keyboardView.hideVoiceMode()
        toast(message)
        hideUndo()
        refreshSuggestions()
    }

    private fun cancelDictation() {
        generation++
        dictationActive = false
        transcribing = false
        recorder?.let { active -> captureWorker.execute { active.cancel() } }
        recorder = null
        abandonAudioFocus()
        if (::keyboardView.isInitialized) {
            keyboardView.setRecording(false)
            keyboardView.setProcessing(false)
            keyboardView.hideVoiceMode()
            keyboardView.setStatus(if (passwordField) "Voice typing is off in password fields" else "Tap the mic and speak")
        }
    }

    private fun hasMicrophonePermission(): Boolean =
        checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun openParakey() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun requestAudioFocus() {
        if (audioManager == null) {
            audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        }
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            val session = generation
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setOnAudioFocusChangeListener { change ->
                    if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                        mainHandler.post { if (session == generation && dictationActive) stopDictation() }
                    }
                }
                .build()
            focusRequest = request
            manager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        }
    }

    private fun abandonAudioFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            focusRequest?.let { manager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(null)
        }
    }

    fun applyAppearance() {
        if (!::keyboardView.isInitialized) return
        keyboardView.applyStyle(settings, resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)
        if (Build.VERSION.SDK_INT >= 30) {
            // The system draws its own hide and switch buttons under the keys. Tell it what they sit on.
            val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            // Under a floating keyboard that is the app itself, so follow the phone's own light or dark look.
            val bright = if (settings.layoutMode == 2) (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) !=
                Configuration.UI_MODE_NIGHT_YES else android.graphics.Color.luminance(keyboardView.palette.background) > .5f
            window?.window?.insetsController?.setSystemBarsAppearance(if (bright) light else 0, light)
        }
        host.configure(settings.layoutMode == 2 && !passwordField && !numericField,
            keyboardView.palette.background, keyboardView.palette.hint)
        val numeric = numericField && (settings.numericPadEnabled || passwordField)
        val flags = currentInputEditorInfo?.inputType ?: 0
        val info = currentInputEditorInfo
        val action = if (info == null || info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) "" else
            when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
                EditorInfo.IME_ACTION_DONE -> "Done"
                EditorInfo.IME_ACTION_NEXT -> "Next"
                EditorInfo.IME_ACTION_SEARCH -> "Search"
                EditorInfo.IME_ACTION_GO -> "Go"
                EditorInfo.IME_ACTION_SEND -> "Send"
                EditorInfo.IME_ACTION_PREVIOUS -> "Prev"
                else -> ""
            }
        val shortcut = when (flags and (InputType.TYPE_MASK_CLASS or InputType.TYPE_MASK_VARIATION)) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> "@"
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI -> "/"
            else -> if (style == Style.CODE) "_" else ","
        }
        keyboardView.setEditor(flags and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_PHONE, shortcut, action, passwordField)
        keyboardView.setNumberPadOptions(
            decimal = numeric && !passwordField && flags and InputType.TYPE_NUMBER_FLAG_DECIMAL != 0,
            signed = numeric && !passwordField && flags and InputType.TYPE_NUMBER_FLAG_SIGNED != 0,
        )
        keyboardView.setNumericOnly(numeric)
        keyboardView.setEmojiRecents(if (passwordField) emptyList() else settings.emojiRecents)
        keyboardView.setFeedback(settings.hapticsEnabled, settings.soundEnabled)
    }

    // ---- Debug hooks used by the verification harness (debug builds only expose the receiver). ----

    fun debugKeyMap(): String? = if (::keyboardView.isInitialized) keyboardView.debugKeyMap() else null

    fun debugState(): String? {
        if (!::keyboardView.isInitialized) return null
        val base = keyboardView.debugState().trimEnd('}')
        val palette = KeyboardTheme.palette(this, settings.theme, settings.accent)
        val (hapticEvents, soundEvents) = keyboardView.feedbackCounters()
        val paletteJson = listOf(
            "background" to palette.background,
            "key" to palette.key,
            "text" to palette.text,
            "hint" to palette.hint,
            "accent" to palette.accent,
            "onAccent" to palette.onAccent,
            "suggestionBg" to palette.suggestionBg,
            "suggestionText" to palette.suggestionText,
            "border" to palette.border,
        ).joinToString(",") { (name, color) ->
            "\"$name\":\"#${String.format("%06X", 0xFFFFFF and color)}\""
        }
        return "$base,\"theme\":\"${settings.theme}\",\"accent\":\"${settings.accent}\"," +
            "\"numberRow\":${settings.numberRowEnabled},\"numericPad\":${settings.numericPadEnabled},\"haptics\":${settings.hapticsEnabled}," +
            "\"emojiRecents\":[${settings.emojiRecents.joinToString(",") { "\"${it.replace("\"", "\\\"")}\"" }}]," +
            "\"clipboardRecent\":[${settings.clipboardHistory.joinToString(",") { "\"${it.replace("\"", "\\\"")}\"" }}]," +
            "\"sound\":${settings.soundEnabled},\"hapticEvents\":$hapticEvents,\"soundEvents\":$soundEvents," +
            "\"palette\":{$paletteJson}," +
            "\"modelReady\":${modelRepository.isInstalled()}," +
            "\"passwordField\":$passwordField,\"numericField\":$numericField,\"editorInputType\":${currentInputEditorInfo?.inputType ?: 0}," +
            "\"transcribing\":$transcribing," +
            "\"autocorrect\":${settings.autocorrectEnabled},\"autoCorrectAllowed\":$autoCorrectAllowed," +
            "\"suggestions\":${settings.suggestionsEnabled && !passwordField && !numericField}," +
            "\"autoCap\":${settings.autoCapitalizeEnabled},\"correctionsApplied\":$correctionsApplied," +
            "\"suggestionsCommitted\":$suggestionsCommitted,\"dictSize\":${SuggestionEngine.dictionarySize()}}"
    }

    fun debugMicRect(): android.graphics.RectF? = if (::keyboardView.isInitialized) keyboardView.micRectForDebug() else null

    fun debugStartDictation() = toggleDictation()

    fun debugStopDictation() = stopDictation()

    fun debugCancelDictation() = cancelDictation()

    fun debugInjectWav(path: String) {
        val base = getExternalFilesDir(null) ?: filesDir
        val file = if (path.startsWith("/")) File(path) else File(base, path)
        if (!file.isFile) {
            toast("Test WAV not found")
            return
        }
        if (!modelRepository.isInstalled()) {
            toast("Speech model not installed")
            return
        }
        cancelDictation()
        transcribing = true
        val requestGeneration = generation
        keyboardView.showVoiceMode()
        keyboardView.setProcessing(true)
        keyboardView.setStatus("Transcribing…")
        worker.execute {
            try {
                if (!engine.awaitReady(120_000)) {
                    throw IllegalStateException(engine.lastError() ?: "Speech model not ready")
                }
                val wav = WavReader.read(file)
                val transcription = engine.transcribe(wav.samples, wav.sampleRate)
                mainHandler.post {
                    if (requestGeneration == generation) finishDictation(transcription)
                }
            } catch (t: Throwable) {
                mainHandler.post {
                    if (requestGeneration == generation) failDictation(t.message ?: "Test transcription failed")
                }
            }
        }
    }

    /** The listening view driven by a recording, for devices without a microphone. */
    fun debugListenWav(path: String) {
        val file = File(getExternalFilesDir(null) ?: filesDir, path)
        if (!file.isFile) return toast("Test WAV not found")
        cancelDictation()
        val session = generation
        dictationActive = true
        keyboardView.showVoiceMode()
        keyboardView.setRecording(true)
        keyboardView.setStatus("Listening…")
        captureWorker.execute {
            val wav = WavReader.read(file)
            val block = wav.sampleRate / 20
            for (at in 0 until wav.samples.size - block step block) {
                if (generation != session) return@execute
                var sum = 0.0
                for (i in at until at + block) sum += wav.samples[i].toDouble() * wav.samples[i]
                val level = com.parakey.keyboard.voice.shownLevel(kotlin.math.sqrt(sum / block).toFloat())
                mainHandler.post { if (generation == session) keyboardView.addAmplitude(level) }
                Thread.sleep(50)
            }
            mainHandler.post { if (generation == session) debugInjectWav(path) }
        }
    }

    fun debugInsertText(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    fun debugSetTheme(theme: String) {
        settings.theme = theme
        applyAppearance()
    }

    fun debugSetAccent(accent: String) {
        settings.accent = accent
        applyAppearance()
    }

    fun debugSetNumericPad(enabled: Boolean) {
        settings.numericPadEnabled = enabled
        applyAppearance()
    }

    fun debugForceNumeric(enabled: Boolean) {
        settings.numericPadEnabled = enabled
        if (::keyboardView.isInitialized) {
            keyboardView.setNumericOnly(enabled)
            keyboardView.setMicEnabled(!enabled, if (enabled) "Number pad" else null)
        }
    }

    fun debugSetNumberRow(enabled: Boolean) {
        settings.numberRowEnabled = enabled
        applyAppearance()
    }

    fun debugSetFeedback(haptics: Boolean, sound: Boolean) {
        settings.hapticsEnabled = haptics
        settings.soundEnabled = sound
        applyAppearance()
        if (::keyboardView.isInitialized) keyboardView.resetFeedbackCounters()
    }

    fun debugResetFeedback() {
        if (::keyboardView.isInitialized) keyboardView.resetFeedbackCounters()
    }

    fun debugEditorText(): String? {
        val ic = currentInputConnection ?: return null
        val before = ic.getTextBeforeCursor(20_000, 0)?.toString().orEmpty()
        val after = ic.getTextAfterCursor(20_000, 0)?.toString().orEmpty()
        return before + after
    }

    fun debugCorrect(word: String): String? =
        SuggestionEngine.correct(word, settings.personalWords, allowTwoEdit = true)

    fun debugResetInputState() {
        if (!::keyboardView.isInitialized) return
        keyboardView.setShiftState(ShiftState.OFF)
        keyboardView.setPage(KeyboardPage.LETTERS)
        keyboardView.setSuggestions(emptyList())
    }

    fun debugSetAutocorrect(enabled: Boolean) {
        settings.autocorrectEnabled = enabled
        refreshSuggestions()
    }

    fun debugSetSuggestions(enabled: Boolean) {
        settings.suggestionsEnabled = enabled
        refreshSuggestions()
    }

    fun debugSetAutoCapitalize(enabled: Boolean) {
        settings.autoCapitalizeEnabled = enabled
        if (!enabled) keyboardView.setShiftState(ShiftState.OFF)
    }

    fun debugAddPersonalWord(word: String) {
        settings.addPersonalWord(word)
        refreshSuggestions()
    }

    fun debugClearInput() {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(10_000, 0)?.length ?: 0
        if (before > 0) ic.deleteSurroundingText(before, 0)
    }
}
