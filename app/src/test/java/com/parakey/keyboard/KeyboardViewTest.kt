package com.parakey.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View.MeasureSpec
import com.parakey.keyboard.keyboard.*
import java.io.File
import java.lang.reflect.Proxy
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyboardViewTest {
    private val view = KeyboardView(RuntimeEnvironment.getApplication())
    private val events = mutableListOf<String>()
    init {
        view.setDimens(KeyboardDimens(topBar = 50f, gap = 5f, keyRadius = 11f))
        view.listener = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(KeyboardView.Listener::class.java)) { _, method, args ->
            events.add(method.name + args?.joinToString().orEmpty())
            null
        } as KeyboardView.Listener
    }

    private fun render(name: String, width: Int = 390, height: Int = 0) {
        view.measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height, if (height == 0) MeasureSpec.UNSPECIFIED else MeasureSpec.EXACTLY))
        view.layout(0, 0, width, view.measuredHeight)
        val bitmap = Bitmap.createBitmap(width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/keyboard/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tap(x: Float, y: Float) {
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(0, 20, action, x, y, 0)
            view.onTouchEvent(event)
            event.recycle()
        }
    }

    @Test fun voiceKeepsKeysAndStopInPlace() {
        render("letters")
        val key = view.keyRectFor("a")!!
        view.showVoiceMode()
        view.setRecording(true)
        view.setStatus("Listening")
        repeat(28) { view.addAmplitude((it * 7 % 13) / 13f) }
        render("listening")
        tap(key.centerX(), key.centerY())
        val mic = view.micRectForDebug()
        tap(mic.centerX(), mic.centerY())
        assertEquals(listOf("onTexta", "onMic"), events)
    }

    @Test fun pinHasCenteredZeroAndNoAlphabetEscape() {
        view.setNumericOnly(true)
        view.setEditor(false, ",", "Done", true)
        view.setMicEnabled(false, "PIN")
        render("pin")
        assertNull(view.keyRectFor("ABC"))
        assertEquals(195f, view.keyRectFor("0")!!.centerX(), 1f)
    }

    @Test fun shortLandscapeFitsAboveNavigation() {
        view.setNumberRow(true)
        view.setBottomInset(24)
        view.setDimens(KeyboardDimens(row = 40f, topBar = 40f, gap = 4f, letterSize = 18f))
        render("landscape", 780, 188)
        assertTrue(view.keyRectFor(".")!!.bottom <= 164)
    }

    @Test fun clipboardPreservesSpacingAndSingleCharacters() {
        val settings = SettingsStore(RuntimeEnvironment.getApplication())
        settings.addClipboardHistory("  paste me  ")
        settings.addClipboardHistory("x")
        assertEquals(listOf("x", "  paste me  "), settings.clipboardHistory)
    }

    @Test fun overlappingThumbsCommitInDownOrder() {
        render("letters")
        val a = view.keyRectFor("a")!!
        val b = view.keyRectFor("b")!!
        val props = Array(2) { i -> MotionEvent.PointerProperties().apply { id = i } }
        val coords = arrayOf(a, b).map { r ->
            MotionEvent.PointerCoords().apply { x = r.centerX(); y = r.centerY() }
        }.toTypedArray()
        for ((count, action) in listOf(1 to 0, 2 to 261, 2 to 262, 1 to 1)) {
            val event = MotionEvent.obtain(0, 10, action, count, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
            view.onTouchEvent(event)
            event.recycle()
        }
        assertEquals(listOf("onTexta", "onTextb"), events)
    }
    @Test fun likelyLetterWinsOnlyAtTheEdge() {
        view.setTypingContext(true, "th", listOf("the", "their"))
        view.setSuggestions(listOf("the", "their", "there"))
        render("predict")
        val e = view.keyRectFor("e")!!
        val r = view.keyRectFor("r")!!
        val edge = (e.right + r.left)/2 + 2
        tap(edge, r.centerY())
        tap(r.centerX(), r.centerY())
        view.setTypingContext(false, "", emptyList())
        tap(edge, r.centerY())
        assertEquals(listOf("onTexte", "onTextr", "onTextr"), events)
    }

    @Test fun repeatedRightwardLandingsMoveOnlyThatThumbsEdge() {
        view.setTypingContext(true, "", emptyList())
        render("letters")
        val e = view.keyRectFor("e")!!
        val r = view.keyRectFor("r")!!
        repeat(12) { tap(e.centerX()+e.width()*.23f, e.centerY()) }
        tap((e.right+r.left)/2+2, r.centerY())
        assertEquals("onTexte", events.last())
        val i = view.keyRectFor("i")!!
        val o = view.keyRectFor("o")!!
        tap((i.right+o.left)/2+2, o.centerY())
        assertEquals("onTexto", events.last())
    }

    @Test fun recentClipsExpireAndRespectSettings() {
        val settings = SettingsStore(RuntimeEnvironment.getApplication())
        settings.addClipboardHistory("temporary")
        assertTrue(settings.clips(System.currentTimeMillis()+3_600_001).isEmpty())
        settings.addClipboardHistory("temporary")
        settings.keepClips = false
        settings.addClipboardHistory("private")
        assertTrue(settings.clipboardHistory.isEmpty())
    }

    @Test fun clipboardScrollDoesNotPasteAndCardsFollowTheFinger() {
        val clips = listOf("Meet by the station", "Milk, eggs, coffee and fresh bread", "Dinner at seven", "See you soon", "Last entry")
        view.setClipboardData(clips, "On my way")
        view.showClipboardMode()
        render("clipboard")
        tap(100f, 78f)
        tap(100f, 148f)
        for ((action, y) in listOf(0 to 230f, 2 to 140f, 1 to 140f)) {
            view.onTouchEvent(MotionEvent.obtain(0, 50, action, 100f, y, 0))
        }
        render("more")
        tap(100f, 240f)
        tap(360f, 25f)
        assertEquals(listOf("onClipboardPaste", "onClipboardItemMeet by the station",
            "onClipboardItemLast entry", "onClipboardClose"), events)
        view.setBottomInset(24)
        view.setPalette(KeyboardTheme.palette(view.context, "dark", "violet"))
        view.setDimens(KeyboardDimens(topBar = 40f))
        view.showClipboardMode()
        render("wide-clips", 780, 208)
    }

    @Test fun changingClipboardWhileTouchingCancelsPaste() {
        view.setClipboardData(emptyList(), "First")
        view.showClipboardMode()
        render("current")
        view.onTouchEvent(MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 68f, 72f, 0))
        view.setClipboardData(emptyList(), "Second")
        view.onTouchEvent(MotionEvent.obtain(0, 50, MotionEvent.ACTION_UP, 68f, 72f, 0))
        assertTrue(events.isEmpty())
    }

    @Test fun emptyClipboardHasNoActionsExceptClose() {
        view.showClipboardMode()
        render("empty")
        tap(50f, 80f)
        tap(180f, 20f)
        tap(360f, 25f)
        assertEquals(listOf("onClipboardClose"), events)
    }

    @Test fun phoneAndEmailShortcuts() {
        view.setEditor(true, ",", "Next", false)
        view.setNumericOnly(true)
        view.setMicEnabled(false, "Phone")
        render("phone")
        for (symbol in listOf("+", "*", "#", "0")) assertNotNull(view.keyRectFor(symbol))
        view.setNumericOnly(false)
        view.setMicEnabled(true)
        view.setStatus("Tap the mic and speak")
        view.setEditor(false, "@", "Send", false)
        view.setPalette(KeyboardTheme.palette(view.context, "dark", "violet"))
        render("email")
        assertNotNull(view.keyRectFor("@"))
    }

    @Test fun fastDragOnSpaceMovesTheCursor() {
        render("letters")
        val space = view.keyRectFor("space")!!
        for ((action, offset) in listOf(0 to 0, 2 to 35, 1 to 35)) {
            view.onTouchEvent(MotionEvent.obtain(0, 50, action, space.centerX()+offset, space.centerY(), 0))
        }
        assertEquals(listOf("onCursorMove1", "onCursorMove1"), events)
    }

    @Test fun punctuationCommandsAreOptional() {
        val input = "hello comma world new paragraph next question mark"
        assertEquals("Hello, world\n\nnext?", com.parakey.keyboard.text.TextPostProcessor.clean(input, true))
        assertEquals("Hello comma world new paragraph next question mark", com.parakey.keyboard.text.TextPostProcessor.clean(input))
    }
    @Test fun glideUsesLocalWordsAndCanBeCancelled() {
        com.parakey.keyboard.text.SuggestionEngine.initialize(view.context)
        view.glideEnabled = true
        render("letters")
        fun glide(word: String, cancel: Boolean) {
            word.forEachIndexed { index, c ->
                val rect = view.keyRectFor(c.toString())!!
                val action = when (index) {
                    0 -> MotionEvent.ACTION_DOWN
                    word.lastIndex -> if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
                    else -> MotionEvent.ACTION_MOVE
                }
                view.onTouchEvent(MotionEvent.obtain(0, 20L*index, action, rect.centerX(), rect.centerY(), 0))
                if (index == word.lastIndex-1) render("glide")
            }
        }
        glide("world", true)
        assertTrue(events.isEmpty())
        glide("hello", false)
        glide("world", false)
        assertEquals(listOf("onGlidehello", "onGlideworld"), events)
    }

    @Test fun repeatedLowLandingsAdjustAcrossRows() {
        view.setTypingContext(true, "", emptyList())
        render("letters")
        val e = view.keyRectFor("e")!!
        val d = view.keyRectFor("d")!!
        repeat(12) {
            tap(e.centerX(), e.centerY()+e.height()*.27f)
            view.setSuggestions(listOf("word$it"))
        }
        tap(e.centerX(), (e.bottom+d.top)/2+2)
        assertEquals("onTexte", events.last())
        tap(d.centerX(), d.centerY())
        assertEquals("onTextd", events.last())
    }

    @Test fun rollingTapsDoNotReverseWhenLastFingerLiftsFirst() {
        render("letters")
        fun send(action: Int, ids: List<Int>) {
            val props = ids.map { MotionEvent.PointerProperties().apply { id = it } }.toTypedArray()
            val coords = ids.map {
                val r = view.keyRectFor("abc"[it].toString())!!
                MotionEvent.PointerCoords().apply { x = r.centerX(); y = r.centerY() }
            }.toTypedArray()
            val e = MotionEvent.obtain(0, 10, action, ids.size, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
            view.onTouchEvent(e)
            e.recycle()
        }
        send(0, listOf(0))
        send(261, listOf(0,1))
        send(6, listOf(0,1))
        send(261, listOf(1,2))
        send(262, listOf(1,2))
        send(1, listOf(1))
        assertEquals(listOf("onTexta", "onTextb", "onTextc"), events)
    }

    @Test fun oneHandedLayoutKeepsMarginInactiveAndTracksHeight() {
        val settings = SettingsStore(view.context)
        view.applyStyle(settings, false)
        render("normal-size")
        val old = view.height
        settings.widthPercent = 80
        settings.heightPercent = 115
        settings.alignment = 1
        view.applyStyle(settings, false)
        render("right-hand")
        assertTrue(view.height > old)
        val q = view.keyRectFor("q")!!
        assertTrue(q.left >= 77)
        tap(20f, q.centerY())
        tap(q.centerX(), q.centerY())
        assertEquals(listOf("onTextq"), events)
        settings.alignment = -1
        view.applyStyle(settings, true)
        render("left-hand", 720, 220)
        assertTrue(view.keyRectFor("p")!!.right <= 580)
    }

    @Test fun personalSwipeCanEndJustAcrossAKeyBoundary() {
        com.parakey.keyboard.text.SuggestionEngine.initialize(view.context)
        view.glideEnabled = true
        view.glideVocabulary = setOf("parakey")
        render("letters")
        "parakey".forEachIndexed { i, c ->
            val r = view.keyRectFor(c.toString())!!
            val action = when(i) { 0 -> 0; 6 -> 1; else -> 2 }
            val x = if (i == 6) r.right + 4 else r.centerX()
            view.onTouchEvent(MotionEvent.obtain(0, 30L*i, action, x, r.centerY(), 0))
        }
        assertEquals(listOf("onGlideparakey"), events)
    }

    @Test fun smallFingerDriftAtReleaseKeepsConfidentKeyDown() {
        render("letters")
        val e = view.keyRectFor("e")!!
        val r = view.keyRectFor("r")!!
        val x = e.centerX() + e.width() * .28f
        view.onTouchEvent(MotionEvent.obtain(0, 1, 0, x, e.centerY(), 0))
        view.onTouchEvent(MotionEvent.obtain(0, 54, 1, (e.right + r.left)/2+1f, e.centerY(), 0))
        assertEquals(listOf("onTexte"), events)
    }

    @Test fun calibrationSurvivesViewRecreationButDoesNotCrossOrientation() {
        val settings = SettingsStore(view.context)
        view.applyStyle(settings, false)
        view.setTypingContext(true, "", emptyList())
        render("letters")
        val e = view.keyRectFor("e")!!
        repeat(18) { tap(e.centerX()+e.width()*.25f, e.centerY()) }
        fun replay(landscape: Boolean) {
            val replacement = KeyboardView(view.context)
            replacement.listener = view.listener
            replacement.applyStyle(settings, landscape)
            replacement.setTypingContext(true, "", emptyList())
            replacement.layout(0, 0, 390, 270)
            val a = replacement.keyRectFor("e")!!
            val b = replacement.keyRectFor("r")!!
            for (action in listOf(0,1)) replacement.onTouchEvent(MotionEvent.obtain(0, 20,
                action, (a.right+b.left)/2 + 2, b.centerY(), 0))
        }
        replay(false)
        assertEquals("onTexte", events.last())
        replay(true)
        assertEquals("onTextr", events.last())
    }

    @Test fun wordTraceOffersHelloForAmbiguousJButNeverForCentredJ() {
        com.parakey.keyboard.text.SuggestionEngine.initialize(view.context)
        render("letters")
        repeat(2) { attempt ->
            view.setTypingContext(true, "", emptyList())
            for (c in "jello") {
                val r = view.keyRectFor(c.toString())!!
                val x = if (c == 'j' && attempt == 0) r.left else r.centerX()
                tap(x, r.centerY())
            }
            assertEquals(if (attempt == 0) "hello" else null, view.touchSuggestion("jello"))
            view.finishTyping()
            assertNull(view.touchSuggestion("jello"))
        }
    }

    @Test fun cursorSensitivityIsApplied() {
        val settings = SettingsStore(view.context)
        settings.cursorStep = 8
        view.applyStyle(settings, false)
        render("letters")
        val space = view.keyRectFor("space")!!
        for ((action, offset) in listOf(0 to 0, 2 to 35, 1 to 35)) {
            view.onTouchEvent(MotionEvent.obtain(0, 50, action, space.centerX()+offset, space.centerY(), 0))
        }
        assertEquals(List(4) { "onCursorMove1" }, events)
    }

    @Test fun holdBackspaceAcceleratesAndStopsOnCancel() {
        render("letters")
        val r = view.keyRectFor("m")!!
        val x = view.width - 16f
        val looper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        fun waitMs(ms: Long) = looper.idleFor(ms, java.util.concurrent.TimeUnit.MILLISECONDS)
        view.onTouchEvent(MotionEvent.obtain(0, 0, 0, x, r.centerY(), 0))
        waitMs(399)
        assertTrue(events.isEmpty())
        waitMs(501)
        val early = events.size
        assertTrue(early in 3..6)
        waitMs(1500)
        val count = events.size
        waitMs(500)
        assertTrue(events.size - count >= 11)
        assertTrue(events.all { it == "onBackspace" })
        view.onTouchEvent(MotionEvent.obtain(0, 2900, 3, x, r.centerY(), 0))
        val done = events.size
        waitMs(500)
        assertEquals(done, events.size)
    }

    @Test fun resetErasesKeyCalibrationAndDisabledPersistenceStaysLocal() {
        val settings = SettingsStore(view.context)
        view.applyStyle(settings, false)
        view.setTypingContext(true, "", emptyList())
        render("letters")
        val e = view.keyRectFor("e")!!
        val r = view.keyRectFor("r")!!
        repeat(15) { tap(e.centerX() + e.width()*.24f, e.centerY()) }
        view.resetCalibration()
        tap((e.right+r.left)/2 + 2, e.centerY())
        assertEquals("onTextr", events.last())
        settings.rememberTouch = false
        view.applyStyle(settings, false)
        repeat(15) { tap(e.centerX() + e.width()*.24f, e.centerY()) }
        view.finishTyping()
        settings.rememberTouch = true
        view.applyStyle(settings, false)
        tap((e.right+r.left)/2 + 2, e.centerY())
        assertEquals("onTextr", events.last())
    }

    @Test fun topRowPreviewAndRealCompletions() {
        val engine = com.parakey.keyboard.text.SuggestionEngine
        engine.initialize(view.context)
        val items = engine.suggestions("", "thank you very")
        assertTrue("much" in items)
        view.setSuggestions(items)
        render("context")
        val q = view.keyRectFor("q")!!
        view.onTouchEvent(MotionEvent.obtain(0, 0, 0, q.centerX(), q.centerY(), 0))
        render("preview-key")
        view.onTouchEvent(MotionEvent.obtain(0, 1, 3, q.centerX(), q.centerY(), 0))
        assertTrue(events.isEmpty())
    }

    @Test fun searchesNeverTypeTheQueryIntoTheEditor() {
        fun type(query: String) {
            for (c in query) view.keyRectFor(c.toString())!!.let { tap(it.centerX(), it.centerY()) }
        }
        view.setPage(KeyboardPage.EMOJI)
        render("emoji-home")
        tap(190f, 20f)
        type("rocket")
        render("emoji-search")
        assertTrue(events.isEmpty())
        tap(115f, 24f)
        assertEquals(listOf("onText🚀"), events)
        view.setPage(KeyboardPage.LETTERS)
        view.setClipboardData(listOf("tomorrow", "coffee nearby"), "")
        view.showClipboardMode()
        render("clips-v2")
        tap(300f, 20f)
        type("coffee")
        render("clip-search")
        tap(115f, 24f)
        assertEquals(listOf("onText🚀", "onClipboardItemcoffee nearby"), events)
    }

    @Test fun splitLeavesTheHingeUntappable() {
        val prefs = SettingsStore(view.context)
        prefs.layoutMode = 1
        view.applyStyle(prefs, true)
        render("split", 780, 210)
        val t = view.keyRectFor("t")!!
        val y = view.keyRectFor("y")!!
        assertTrue(y.left - t.right > 100f)
        tap(390f, t.centerY())
        assertTrue(events.isEmpty())
        tap(t.centerX(), t.centerY())
        tap(y.centerX(), y.centerY())
        assertEquals(listOf("onTextt","onTexty"), events)
    }

    @Test fun floatingPanelStaysWithinTheWindow() {
        val host = KeyboardHost(view.context)
        val prefs = SettingsStore(view.context)
        prefs.layoutMode = 2
        prefs.theme = "dark"
        prefs.accent = "violet"
        host.keys.applyStyle(prefs, false)
        host.keys.setSuggestions(listOf("there", "back", "home"))
        host.configure(true, host.keys.palette.background, host.keys.palette.hint)
        host.measure(MeasureSpec.makeMeasureSpec(390, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(400, MeasureSpec.EXACTLY))
        host.layout(0,0,390,400)
        val bitmap = Bitmap.createBitmap(390,400,Bitmap.Config.ARGB_8888)
        host.draw(Canvas(bitmap))
        val panel = host.getChildAt(0)
        assertTrue(host.keys.top >= (panel as android.view.ViewGroup).getChildAt(1).bottom)
        assertTrue(panel.top > 0 && panel.bottom <= 400 && panel.right < 390)
        assertEquals(0,bitmap.getPixel(0,0))
        File("build/keyboard").mkdirs()
        File("build/keyboard/floating.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
    }

    private fun picture(of: KeyboardView): Bitmap {
        of.measure(MeasureSpec.makeMeasureSpec(390, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        of.layout(0, 0, 390, of.measuredHeight)
        return Bitmap.createBitmap(390, of.height, Bitmap.Config.ARGB_8888).also { of.draw(Canvas(it)) }
    }

    @Test fun savedDrawingNeverGoesStale() {
        val prefs = SettingsStore(view.context)
        prefs.theme = "light"
        val changes = listOf<Pair<String, (KeyboardView) -> Unit>>(
            "shift" to { it.setShiftState(ShiftState.CAPS) },
            "suggestions" to { it.setSuggestions(listOf("one", "two", "three")) },
            "mic" to { it.setMicEnabled(false, "Voice off") },
            "theme" to { it.applyStyle(prefs, false) },
            "numbers" to { it.setNumberRow(false) },
        )
        val lived = KeyboardView(view.context)
        picture(lived)
        for (n in 1..changes.size) {
            changes[n - 1].second(lived)
            val fresh = KeyboardView(view.context)
            for (change in changes.take(n)) change.second(fresh)
            assertTrue("after ${changes[n - 1].first}", picture(lived).sameAs(picture(fresh)))
        }
    }

    @Test fun swipingLeavesNoKeyLookingHeld() {
        view.glideEnabled = true
        val resting = picture(view)
        val from = view.keyRectFor("w")!!
        val to = view.keyRectFor("o")!!
        fun send(action: Int, x: Float) = MotionEvent.obtain(0, 20, action, x, from.centerY(), 0).let { view.onTouchEvent(it); it.recycle() }
        send(MotionEvent.ACTION_DOWN, from.centerX())
        assertFalse(resting.sameAs(picture(view)))
        var x = from.centerX()
        while (x < to.centerX()) { x += 8f; send(MotionEvent.ACTION_MOVE, x) }
        org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(400))
        val during = picture(view)
        for (letter in "wertyuio") {
            val r = view.keyRectFor(letter.toString())!!
            val px = (r.left + 6).toInt()
            val py = (r.bottom - 6).toInt()
            assertEquals(letter.toString(), resting.getPixel(px, py), during.getPixel(px, py))
        }
        send(MotionEvent.ACTION_CANCEL, x)
    }

    @Test fun keysStayClearOfASidewaysCutout() {
        val host = KeyboardHost(view.context)
        host.configure(false, host.keys.palette.background, host.keys.palette.hint)
        host.setSideInsets(48, 0)
        host.measure(MeasureSpec.makeMeasureSpec(780, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
        host.layout(0, 0, 780, host.measuredHeight)
        assertEquals(780, host.width)
        assertEquals(48, host.getChildAt(0).left)
        assertEquals(780, host.getChildAt(0).right)
        val bitmap = Bitmap.createBitmap(780, host.height, Bitmap.Config.ARGB_8888).also { host.draw(Canvas(it)) }
        assertEquals(host.keys.palette.background, bitmap.getPixel(10, host.height / 2))
    }

    @Test fun shownLoudnessRisesSmoothlyAndStaysInRange() {
        val levels = listOf(0f, .01f, .05f, .2f, .6f, 1f).map { com.parakey.keyboard.voice.shownLevel(it) }
        assertEquals(.02f, levels.first(), 0f)
        assertEquals(levels.sorted(), levels)
        assertTrue(levels.all { it in 0f..1f } && levels[3] in .5f..(.9f))
    }
}
