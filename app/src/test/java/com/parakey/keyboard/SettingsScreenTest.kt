package com.parakey.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenTest {
    private val settings = SettingsStore(RuntimeEnvironment.getApplication())

    private fun screen(theme: String): ScrollView {
        settings.autoUpdateCheck = false
        settings.theme = theme
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        return (content.getChildAt(0) as ViewGroup).getChildAt(0) as ScrollView
    }

    private fun View.findLabel(label: String): TextView? {
        if (this is TextView && text.toString() == label) return this
        if (this is ViewGroup) for (i in 0 until childCount) getChildAt(i).findLabel(label)?.let { return it }
        return null
    }

    private fun ScrollView.render(name: String, w: Int = 390, h: Int = 844) {
        measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        (parent as View).background.apply { setBounds(0, 0, w, h); draw(canvas) }
        canvas.translate(0f, -scrollY.toFloat())
        draw(canvas)
        val file = File("build/keyboard/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun settings() {
        val screen = screen("light")
        screen.render("settings")
        assertNotNull(screen.findLabel("Adaptive touch"))
    }

    @Test fun setupDisclosureAndLiveLayout() {
        settings.numberRowEnabled = false
        val screen = screen("light")
        val details = screen.findViewById<View>(R.id.setup_details)
        val setup = screen.findViewById<View>(R.id.setup_row)
        val preview = screen.findViewById<View>(R.id.keyboard_preview)
        assertEquals(View.GONE, details.visibility)
        assertTrue(setup.performClick())
        screen.render("setup")
        assertEquals(View.VISIBLE, details.visibility)
        assertTrue(setup.performClick())
        val height = preview.height
        val row = screen.findLabel("Number row")!!.parent.parent as View
        assertTrue(row.performClick())
        screen.render("numbers")
        assertTrue(SettingsStore(screen.context).numberRowEnabled)
        assertTrue(preview.height > height)
        assertTrue(row.performClick())
        screen.render("layout-restored")
        assertEquals(height, preview.height)
        screen.scrollTo(0, 850)
        assertEquals(850, screen.scrollY)
        screen.render("typing-settings")
    }

    @Test fun resizeFromSettings() {
        val screen = screen("dark")
        screen.render("before-resize")
        val preview = screen.findViewById<com.parakey.keyboard.keyboard.KeyboardView>(R.id.keyboard_preview)
        val old = preview.height
        val width = preview.keyRectFor("q")!!.width()
        screen.findLabel("Width")!!.let {
            val container = it.parent.parent as ViewGroup
            (container.getChildAt(1) as android.widget.SeekBar).progress = 1
        }
        screen.findLabel("Height")!!.let {
            val container = it.parent.parent as ViewGroup
            (container.getChildAt(1) as android.widget.SeekBar).progress = 8
        }
        assertTrue(screen.findLabel("Right")!!.performClick())
        screen.render("resized")
        assertTrue(preview.height > old)
        assertTrue(preview.keyRectFor("q")!!.width() < width)
        assertTrue(preview.keyRectFor("q")!!.left > 40)
        assertEquals(1, settings.alignment)
        screen.scrollTo(0, 565)
        screen.render("size-controls", 390, 600)
    }

    @Test fun dark() {
        screen("dark").render("settings-dark")
    }

    @Test fun advancedControlsSaveAndDiscloseRelatedOptions() {
        val screen = screen("light")
        screen.render("all-settings")
        fun toggle(title: String) {
            val label = requireNotNull(screen.findLabel(title)) { title }
            assertTrue((label.parent.parent as View).performClick())
        }
        fun show(title: String, name: String) {
            val label = screen.findLabel(title)!!
            val location = android.graphics.Rect()
            label.getDrawingRect(location)
            screen.offsetDescendantRectToMyCoords(label, location)
            screen.scrollTo(0, location.top - 16)
            screen.render(name, 390, 690)
        }
        assertTrue(screen.findLabel("Gentle")!!.performClick())
        assertEquals(0, settings.correctionLevel)
        toggle("Expand shortcuts")
        assertTrue(settings.expandShortcuts)
        show("Typing", "typing-controls")
        toggle("Custom vibration")
        assertTrue(settings.customHaptics)
        screen.render("custom-haptics")
        show("Key feedback", "feedback-controls")
        toggle("Voice commands")
        toggle("Remove fillers")
        assertTrue(settings.voiceEdits && settings.cleanFillers)
        show("Dictation", "dictation-controls")
    }
}
