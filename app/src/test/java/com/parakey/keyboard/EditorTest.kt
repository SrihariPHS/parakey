package com.parakey.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import com.parakey.keyboard.keyboard.KeyboardView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EditorTest {
    private val ime = Robolectric.buildService(ParakeyImeService::class.java).create().get()
    private val host = ime.onCreateInputView() as com.parakey.keyboard.keyboard.KeyboardHost
    private val view = host.keys
    private val clipboard = ime.getSystemService(ClipboardManager::class.java)!!

    private fun editor(type: Int, noLearning: Boolean = false, pkg: String = ""): EditText {
        val field = EditText(ime).apply { inputType = type }
        val info = EditorInfo()
        val connection = field.onCreateInputConnection(info)!!
        info.packageName = pkg
        if (noLearning) info.imeOptions = info.imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        ime.onCreateInputMethodInterface().startInput(connection, info)
        ime.onStartInputView(info, false)
        return field
    }

    @Test fun pasteFromSystemClipboardReplacesOnlySelectedText() {
        val field = editor(InputType.TYPE_CLASS_TEXT)
        field.setText("one two")
        field.setSelection(0, 3)
        clipboard.setPrimaryClip(ClipData.newPlainText("", "three"))
        ime.onClipboardRequest()
        ime.onClipboardPaste()
        assertEquals("three two", field.text.toString())
        assertFalse(view.isClipboardMode())
        assertEquals(listOf("three"), SettingsStore(ime).clipboardHistory)
    }

    @Test fun pinDoesNotLearnOrCopyAndBackspaceDeletesDigits() {
        SettingsStore(ime).numericPadEnabled = false
        val field = editor(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        assertTrue(view.isNumericOnly())
        ime.onText("1")
        ime.onText("2")
        ime.onBackspace()
        assertEquals("1", field.text.toString())
        field.selectAll()
        ime.onClipboardRequest()
        assertFalse(view.isClipboardMode())
        assertFalse(clipboard.hasPrimaryClip())
        assertTrue(SettingsStore(ime).clipboardHistory.isEmpty())
    }

    @Test fun passwordDoesNotAutocorrect() {
        val field = editor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        ime.onText("teh")
        ime.onSpace()
        assertEquals("teh ", field.text.toString())
    }

    @Test fun sensitivePasteIsNotSaved() {
        val field = editor(InputType.TYPE_CLASS_TEXT)
        val data = ClipData.newPlainText("", "  sample  ")
        data.description.extras = android.os.PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        clipboard.setPrimaryClip(data)
        ime.onClipboardPaste()
        assertEquals("  sample  ", field.text.toString())
        assertTrue(SettingsStore(ime).clipboardHistory.isEmpty())
    }

    @Test fun backspaceRestoresCorrectionAndPreservesEmoji() {
        val field = editor(InputType.TYPE_CLASS_TEXT)
        ime.onText("teh")
        ime.onSpace()
        assertEquals("the ", field.text.toString())
        ime.onBackspace()
        assertEquals("teh ", field.text.toString())
        ime.onText("😀")
        ime.onBackspace()
        assertEquals("teh ", field.text.toString())
    }

    @Test fun changingFieldsDoesNotCarryUndoOrClipboardAcross() {
        val first = editor(InputType.TYPE_CLASS_TEXT)
        ime.onGlide("hello")
        assertEquals("hello", first.text.toString())
        ime.onClipboardRequest()
        val second = editor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        second.setText("hello")
        second.setSelection(5)
        ime.onUndo()
        assertFalse(view.isClipboardMode())
        assertEquals("hello", second.text.toString())
    }

    @Test fun repeatedUndoProtectsTheOriginal() {
        SettingsStore(ime).expandShortcuts = true
        val field = editor(InputType.TYPE_CLASS_TEXT)
        repeat(2) {
            ime.onText("idk")
            ime.onSpace()
            ime.onBackspace()
        }
        ime.onText("idk")
        ime.onSpace()
        assertEquals("idk idk idk ", field.text.toString())
    }

    @Test fun explicitPersonalWordsWinEvenAgainstShortcuts() {
        SettingsStore(ime).expandShortcuts = true
        SettingsStore(ime).addPersonalWord("btw")
        val field = editor(InputType.TYPE_CLASS_TEXT)
        ime.onText("btw")
        ime.onSpace()
        assertEquals("btw ", field.text.toString())
    }

    @Test fun twoWordsOfContextChangeCompletions() {
        val engine = com.parakey.keyboard.text.SuggestionEngine
        assertEquals("to", engine.suggestions("", "look forward").firstOrNull())
        assertEquals("you", engine.suggestions("y", "how are").firstOrNull())
        assertEquals("of", engine.suggestions("", "take care").firstOrNull())
    }

    @Test fun phraseLearningRequiresOptInAndHonoursPrivateEditorsAndReset() {
        val settings = SettingsStore(ime)
        settings.autocorrectEnabled = false
        fun enter(private: Boolean) {
            val field = editor(InputType.TYPE_CLASS_TEXT, private)
            repeat(2) {
                field.setText("")
                ime.onText("project nebula")
                ime.onSpace()
            }
        }
        enter(false)
        settings.learnPhrases = true
        enter(true)
        assertTrue(TypingMemory(ime).following("project").isEmpty())
        enter(false)
        assertEquals(listOf("nebula"), TypingMemory(ime).following("project"))
        ime.resetLearning()
        assertTrue(TypingMemory(ime).following("project").isEmpty())
    }

    @Test fun contextCanOfferARealWordAlternativeWithoutReplacingTypedText() {
        val engine = com.parakey.keyboard.text.SuggestionEngine
        assertTrue("meet" in engine.suggestions("meat", "i will"))
        assertTrue("there" in engine.suggestions("their", "see you"))
        val field = editor(InputType.TYPE_CLASS_TEXT)
        ime.onText("I will meat")
        ime.onSpace()
        assertEquals("I will meat ", field.text.toString())
    }

    @Test fun dontRewritePartsOfAddressesAndIdentifiersInChat() {
        SettingsStore(ime).expandShortcuts = true
        val field = editor(InputType.TYPE_CLASS_TEXT)
        ime.onText("dev@teh")
        ime.onSpace()
        ime.onText("build_idk")
        ime.onSpace()
        assertEquals("dev@teh build_idk ", field.text.toString())
    }

    @Test fun privateEditorsNeverPersistRejectedCorrections() {
        SettingsStore(ime).expandShortcuts = true
        SettingsStore(ime).learnPhrases = true
        editor(InputType.TYPE_CLASS_TEXT, true)
        repeat(2) {
            ime.onText("btw")
            ime.onSpace()
            ime.onBackspace()
        }
        assertTrue(TypingMemory(ime).protectedWords().isEmpty())
    }

    @Test fun rejectedCorrectionsPersistOnlyWithPermission() {
        SettingsStore(ime).expandShortcuts = true
        SettingsStore(ime).learnPhrases = true
        editor(InputType.TYPE_CLASS_TEXT)
        repeat(2) {
            ime.onText("btw")
            ime.onSpace()
            ime.onBackspace()
        }
        assertTrue("btw" in TypingMemory(ime).protectedWords())
    }

    @Test fun repairsMissingSpacesAndExtraLettersAndSupportsUndo() {
        val field = editor(InputType.TYPE_CLASS_TEXT)
        for ((raw, expected) in listOf("howareyou" to "how are you", "thankyou" to "thank you",
            "seeyou" to "see you", "goood" to "good", "happyy" to "happy")) {
            field.setText("")
            ime.onText(raw)
            ime.onSpace()
            assertEquals("$expected ", field.text.toString())
            ime.onBackspace()
            assertEquals("$raw ", field.text.toString())
        }
    }

    @Test fun contextualGrammarIsOfferedWithoutSilentlyRewriting() {
        val engine = com.parakey.keyboard.text.SuggestionEngine
        assertTrue("send" in engine.suggestions("sent", "can you"))
        assertTrue("they're" in engine.suggestions("their", ""))
        assertEquals("way", engine.suggestions("", "i'm on my").first())
    }

    @Test fun accidentalSpellingChangesDoNotExpandInformalText() {
        val field = editor(InputType.TYPE_CLASS_TEXT)
        for (raw in listOf("lol","bruh","ngl","rn","tbh","idk","gonna","wanna","omw","pls")) {
            field.setText("")
            ime.onText(raw)
            ime.onSpace()
            assertEquals("$raw ", field.text.toString())
        }
    }

    @Test fun quantisedNetworkMatchesExportedTopPredictions() {
        val engine = com.parakey.keyboard.text.SuggestionEngine
        assertEquals(listOf("much", "good", "long"), engine.neuralPredictions("thank you very").take(3))
        assertEquals(listOf("a", "the", "able"), engine.neuralPredictions("you have to be").take(3))
        assertEquals("you have to be", engine.context("I think you have to be "))
    }

    @Test fun frequentExpressionsFollowTheirExactContext() {
        SettingsStore(ime).learnPhrases = true
        val store = TypingMemory(ime)
        repeat(2) { store.record("heading to", "work") }
        repeat(4) { store.record("walking to", "school") }
        assertEquals("work", TypingMemory(ime).following("heading to").first())
        assertEquals("school", TypingMemory(ime).following("walking to").first())
    }

    @Test fun gentleModeLeavesUnknownWordsUntouched() {
        SettingsStore(ime).correctionLevel = 0
        val field = editor(InputType.TYPE_CLASS_TEXT)
        ime.onText("howareyou")
        ime.onSpace()
        ime.onText("teh")
        ime.onSpace()
        assertEquals("howareyou the ",field.text.toString())
    }

    private fun dictate(text: String) = ime.finishDictation(com.parakey.keyboard.voice.Transcription(text, 12, 500))

    @Test fun optionalVoiceCleanupAndNames() {
        val settings = SettingsStore(ime)
        settings.cleanFillers = true
        settings.formatVoice = true
        settings.spokenPunctuation = true
        settings.addPersonalWord("Priya")
        settings.addPersonalWord("GitHub")
        val field = editor(InputType.TYPE_CLASS_TEXT)
        dictate("um, message priya on github new paragraph are you ready")
        assertEquals("Message Priya on GitHub.\n\nAre you ready?", field.text.toString())
        ime.onUndo()
        assertEquals("", field.text.toString())
        dictate("uh, um")
        assertEquals("", field.text.toString())
    }

    @Test fun onlyAnExactOptInVoiceCommandEditsTextAndCanBeUndone() {
        val field = editor(InputType.TYPE_CLASS_TEXT)
        ime.onText("keep this")
        dictate("delete last word")
        assertEquals("keep this Delete last word", field.text.toString())
        ime.onUndo()
        SettingsStore(ime).voiceEdits = true
        dictate("Delete last word.")
        assertEquals("keep ", field.text.toString())
        ime.onUndo()
        assertEquals("keep this", field.text.toString())
        dictate("please delete last word")
        assertEquals("keep this Please delete last word", field.text.toString())
    }

    @Test fun lateVoiceResultCannotEnterPasswordField() {
        val field = editor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
        dictate("hello")
        assertEquals("", field.text.toString())
    }

    @Test fun voiceAliasRespectsBoundariesAndTechnicalSpelling() {
        val settings = SettingsStore(ime)
        settings.formatVoice = true
        settings.addPersonalWord("DevOps", "dev ops")
        val field = editor(InputType.TYPE_CLASS_TEXT)
        dictate("open git hub for dev ops")
        assertEquals("Open GitHub for DevOps.", field.text.toString())
        settings.removePersonalWord("DevOps")
        assertTrue(settings.voiceAliases.isEmpty())
    }

    @Test fun commandUndoDoesNothingAfterCursorMoves() {
        SettingsStore(ime).voiceEdits = true
        val field = editor(InputType.TYPE_CLASS_TEXT)
        ime.onText("keep this")
        dictate("delete last word")
        field.setSelection(0)
        ime.onUndo()
        assertEquals("keep ", field.text.toString())
    }

    @Test fun punctuationCommandsCoexistWithRecognizerPunctuation() {
        val field = editor(InputType.TYPE_CLASS_TEXT)
        val settings = SettingsStore(ime)
        settings.spokenPunctuation = true
        settings.formatVoice = true
        dictate("hello, comma, world. New paragraph. Are you ready question mark.")
        assertEquals("Hello, world.\n\nAre you ready?", field.text.toString())
    }

    @Test fun preservingExplicitCasingAndContractions() {
        val field = editor(InputType.TYPE_CLASS_TEXT)
        val settings = SettingsStore(ime)
        settings.autoCapitalizeEnabled = false
        ime.onText("im")
        ime.onSpace()
        assertEquals("i'm ", field.text.toString())
    }

    @Test fun noCorrectionInMiddleOfWord() {
        val field = editor(InputType.TYPE_CLASS_TEXT)
        field.setText("tehran")
        field.setSelection(3)
        ime.onSpace()
        assertEquals("teh ran", field.text.toString())
    }

    @Test fun longVoiceParagraphsAndFillerOnlyCancellation() {
        val field = editor(InputType.TYPE_CLASS_TEXT)
        val settings = SettingsStore(ime)
        settings.cleanFillers = true
        settings.formatVoice = true
        dictate("um. uh.")
        assertEquals("",field.text.toString())
        dictate("first. second. third. fourth. fifth")
        assertEquals("First. Second. Third. Fourth.\n\nFifth.",field.text.toString())
    }

    @Test fun tappingARealSpatialCandidateReplacesOnlyTheActiveWord() {
        val field = editor(InputType.TYPE_CLASS_TEXT)
        view.layout(0, 0, 390, 280)
        fun tap(x: Float, y: Float) {
            for (action in listOf(0, 1)) view.onTouchEvent(android.view.MotionEvent.obtain(0, 20, action, x, y, 0))
        }
        for (c in "jello") {
            val rect = view.keyRectFor(c.toString())!!
            tap(if (c == 'j') rect.left else rect.centerX(), rect.centerY())
        }
        assertEquals("jello", field.text.toString())
        val first = org.json.JSONObject(view.debugKeyMap()).getJSONArray("suggestions").getJSONObject(0)
        assertEquals("hello", first.getString("label"))
        tap(first.getInt("x")+first.getInt("w")/2f, first.getInt("y")+first.getInt("h")/2f)
        assertEquals("hello ", field.text.toString())
    }

    @Test fun keyboardRemembersSentenceEndingsWithConsent() {
        SettingsStore(ime).learnPhrases = true
        val field = editor(InputType.TYPE_CLASS_TEXT)
        repeat(2) {
            field.setText("")
            ime.onText("meet at sunrise")
            ime.onText(".")
        }
        assertEquals("sunrise", TypingMemory(ime).following("meet at").firstOrNull())
    }

    @Test fun staleSuggestionCannotDeleteTextAroundASelectionOrInsideAWord() {
        val field = editor(InputType.TYPE_CLASS_TEXT)
        field.setText("meet tomorrow")
        field.setSelection(4, 13)
        ime.onSuggestion("meeting")
        assertEquals("meet tomorrow", field.text.toString())
        field.setSelection(7)
        ime.onSuggestion("today")
        assertEquals("meet tomorrow", field.text.toString())
    }

    @Test fun repairSeveralMissingSpacesAndCorrectTheSentence() {
        val field = editor(InputType.TYPE_CLASS_TEXT)
        ime.onText("imgoingtothe")
        ime.onSpace()
        assertEquals("i'm going to the ", field.text.toString())
        ime.onUndo()
        assertEquals("imgoingtothe ", field.text.toString())
    }

    @Test fun speechRestartsAndNames() {
        SettingsStore(ime).apply { cleanFillers = true; formatVoice = true }
        val field = editor(InputType.TYPE_CLASS_TEXT)
        dictate("can you um can you send the open code link")
        assertEquals("Can you send the OpenCode link?", field.text.toString())
    }

    @Test fun swipeOffersAlternativesAndKeepsUndo() {
        SettingsStore(ime).glideTyping = true
        val field = editor(InputType.TYPE_CLASS_TEXT)
        view.layout(0,0,390,280)
        val word = "good"
        word.forEachIndexed { i, c ->
            val r = view.keyRectFor(c.toString())!!
            val action = when (i) { 0 -> 0; word.lastIndex -> 1; else -> 2 }
            view.onTouchEvent(android.view.MotionEvent.obtain(0, 50L*i, action, r.centerX(), r.centerY(), 0))
        }
        assertTrue(view.hasSwipeChoices())
        val chosen = field.text.toString()
        ime.onUpdateSelection(0,0,chosen.length,chosen.length,-1,-1)
        val first = org.json.JSONObject(view.debugKeyMap()).getJSONArray("suggestions").getJSONObject(0)
        val alternative = first.getString("label")
        assertNotEquals(chosen, alternative)
        ime.onSuggestion(alternative)
        assertEquals("$alternative ", field.text.toString())
    }

    @Test fun spanishAlongsideEnglish() {
        SettingsStore(ime).language = 1
        val field = editor(InputType.TYPE_CLASS_TEXT)
        ime.onText("hola")
        ime.onSpace()
        assertEquals("hola ", field.text.toString())
        ime.onText("mañ")
        ime.onSuggestion("mañana")
        assertEquals("hola mañana ", field.text.toString())
        assertTrue("mañana" in com.parakey.keyboard.text.CompanionLanguage(ime, 1).candidates("manana"))
    }

    @Test fun appProfilesResetAtFieldBoundaries() {
        SettingsStore(ime).apply { appAware = true; grammar = true }
        val code = editor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, pkg = "com.termux")
        ime.onText("teh")
        ime.onSpace()
        ime.onText("{")
        ime.onEnter()
        assertEquals("teh {\n    ", code.text.toString())
        val mail = editor(InputType.TYPE_CLASS_TEXT, pkg = "com.google.android.gm")
        dictate("could you sent the link")
        assertEquals("Could you send the link?", mail.text.toString())
        val normal = editor(InputType.TYPE_CLASS_TEXT)
        ime.onText("teh")
        ime.onSpace()
        assertEquals("the ", normal.text.toString())
    }

    @Test fun stopOnlyAfterSustainedSpeechThenQuiet() {
        val gate = com.parakey.keyboard.voice.SpeechEnd(16000)
        assertFalse(gate.update(.001f, 48000))
        assertFalse(gate.update(.05f, 6400))
        assertFalse(gate.update(.001f, 24000))
        assertFalse(gate.update(.08f, 1000))
        assertFalse(gate.update(.001f, 25599))
        assertTrue(gate.update(.001f, 1))
    }

    @Test fun phraseSuggestionOnlyAppliesAtItsOriginalCursor() {
        val field = editor(InputType.TYPE_CLASS_TEXT)
        view.layout(0,0,390,280)
        ime.onText("Ask. how arw yiu")
        assertTrue(view.debugKeyMap().contains("how are you"))
        ime.onSuggestion("how are you")
        assertEquals("Ask. how are you ", field.text.toString())
        ime.onUndo()
        assertEquals("Ask. how arw yiu", field.text.toString())
        ime.onText(" now")
        assertFalse(view.debugKeyMap().contains("how are you"))
    }

    @Test fun floatingHasADragHandleAndPinsAlwaysDock() {
        val settings = SettingsStore(ime)
        settings.layoutMode = 2
        editor(InputType.TYPE_CLASS_TEXT)
        fun layout() {
            host.measure(android.view.View.MeasureSpec.makeMeasureSpec(500,1073741824),
                android.view.View.MeasureSpec.makeMeasureSpec(700,Int.MIN_VALUE))
            host.layout(0,0,500,host.measuredHeight)
        }
        layout()
        val panel = host.getChildAt(0)
        val start = panel.left
        assertTrue(start > 0)
        val grip = (panel as android.view.ViewGroup).getChildAt(1)
        for ((a,x) in listOf(0 to 10f,2 to 160f,1 to 160f)) {
            grip.dispatchTouchEvent(android.view.MotionEvent.obtain(0,1,a,x,10f,0))
        }
        layout()
        assertTrue(panel.left > start)
        editor(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)
        layout()
        assertEquals(500,panel.width)
        assertTrue(view.isNumericOnly())
    }

    @Test fun deletionIndexCoversEverySingleEditIncludingLeadingAndSwappedLetters() {
        val index = com.parakey.keyboard.text.WordIndex(listOf("keyboard", "café", "across"))
        for (miss in listOf("xeyboard", "keuboard", "eyboard", "keyboardd", "keybaord", "keyboar")) {
            assertTrue(miss, "keyboard" in index.candidates(miss))
        }
    }

    @Test fun dictatedRequestKeepsGreetingAndRestoresNames() {
        SettingsStore(ime).apply { cleanFillers = true; formatVoice = true }
        val field = editor(InputType.TYPE_CLASS_TEXT)
        dictate("hey um actually can you send me the um git hub repository for para key tomorrow morning")
        assertEquals("Hey, can you send me the GitHub repository for Parakey tomorrow morning?", field.text.toString())
    }

    @Test fun languagePacksRestoreAccentsAndCapitalisation() {
        for ((id, words) in listOf(2 to ("francais" to "français"), 3 to ("strasse" to "Straße"),
            4 to ("voce" to "você"))) {
            val pack = com.parakey.keyboard.text.CompanionLanguage(ime, id)
            assertTrue(words.second, words.second in pack.candidates(words.first))
            assertTrue(pack.protects(words.second))
        }
    }

    @Test fun chatOffersEmojiAndNotesContinueLists() {
        SettingsStore(ime).appAware = true
        view.layout(0,0,390,280)
        val chat = editor(InputType.TYPE_CLASS_TEXT, pkg = "com.whatsapp")
        ime.onText("thanks")
        assertTrue(view.debugKeyMap().contains("🙏"))
        ime.onSuggestion("🙏")
        assertEquals("thanks 🙏", chat.text.toString())
        val notes = editor(InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE, pkg = "com.google.android.keep")
        ime.onText("- coffee")
        ime.onEnter()
        assertEquals("- coffee\n- ", notes.text.toString())
    }

    @Test fun numberRowDefaultsOnAndRespectsSavedOptOut() {
        editor(InputType.TYPE_CLASS_TEXT)
        view.layout(0, 0, 390, 340)
        for (digit in "1234567890") assertNotNull(view.keyRectFor(digit.toString()))
        SettingsStore(ime).numberRowEnabled = false
        editor(InputType.TYPE_CLASS_TEXT)
        assertNull(view.keyRectFor("1"))
        assertFalse(SettingsStore(ime).numberRowEnabled)
    }

    /** Counts the calls that make the keyboard wait for the app being typed in. */
    private fun countedEditor(): Pair<EditText, () -> Int> {
        val field = EditText(ime).apply { inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES }
        val info = EditorInfo()
        val real = field.onCreateInputConnection(info)!!
        var waits = 0
        val connection = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader,
            arrayOf(android.view.inputmethod.InputConnection::class.java)) { _, method, args ->
            if (method.name.startsWith("get") && method.name != "getHandler") waits++
            method.invoke(real, *args.orEmpty())
        } as android.view.inputmethod.InputConnection
        info.packageName = ""
        ime.onCreateInputMethodInterface().startInput(connection, info)
        ime.onStartInputView(info, false)
        return field to { waits.also { waits = 0 } }
    }

    @Test fun aLetterReadsTheEditorOnce() {
        val (field, waits) = countedEditor()
        ime.onText("H")
        waits()
        ime.onText("e")
        assertEquals(1, waits())
        // The system reports the same cursor back. There is nothing left to do.
        ime.onUpdateSelection(1, 1, 2, 2, -1, -1)
        assertEquals(0, waits())
        ime.onText("y")
        waits()
        ime.onSpace()
        assertTrue(waits() <= 2)
        assertEquals("Hey ", field.text.toString())
    }

    @Test fun movingTheCursorStillRefreshes() {
        val (field, waits) = countedEditor()
        view.layout(0, 0, 390, 280)
        ime.onText("hel")
        assertTrue(view.debugKeyMap().contains("help"))
        field.setSelection(1)
        ime.onUpdateSelection(3, 3, 1, 1, -1, -1)
        assertTrue(waits() > 0)
        assertFalse(view.debugKeyMap().contains("help"))
    }

    @Test fun shiftFollowsTheTextAlreadyRead() {
        countedEditor()
        ime.onText("Hi")
        assertEquals(com.parakey.keyboard.keyboard.ShiftState.OFF, view.shiftState())
        ime.onText(".")
        ime.onSpace()
        assertEquals(com.parakey.keyboard.keyboard.ShiftState.ON, view.shiftState())
        ime.onText("O")
        assertEquals(com.parakey.keyboard.keyboard.ShiftState.OFF, view.shiftState())
        ime.onBackspace()
        assertEquals(com.parakey.keyboard.keyboard.ShiftState.ON, view.shiftState())
    }
}
