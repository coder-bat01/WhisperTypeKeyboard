package me.trion.whispertype.ime

import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.text.InputType
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import me.trion.whispertype.R
import me.trion.whispertype.settings.SetupActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.regex.Pattern
import kotlin.math.hypot

/**
 * End-to-end instrumented tests for dynamic invisible hit targets on the real
 * keyboard: stationary visual bounds, context-driven edge snapping, core safe
 * zone stability, password/TalkBack guards, backspace snap recovery, long-press
 * popups on snapped targets, and border-initiated swipes.
 */
@RunWith(AndroidJUnit4::class)
class DynamicHitTargetIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val appPackage: String
        get() = instrumentation.targetContext.packageName

    @get:Rule
    val activityRule = ActivityScenarioRule(SetupActivity::class.java)

    @Before
    fun showKeyboard() {
        val ime = "$appPackage/${WhisperKeyboardService::class.java.name}"
        // Mid-sentence, so no automatic capitals.
        activityRule.scenario.onActivity { activity ->
            val field = activity.findViewById<EditText>(R.id.test_input)
            field.setText("x ")
            assertTrue("The test field could not receive focus", field.requestFocus())
            field.setSelection(field.text.length)
        }
        val deadline = SystemClock.uptimeMillis() + IME_TIMEOUT_MS
        while (!device.hasObject(By.desc("key-o"))) {
            assertTrue("The keyboard did not appear", SystemClock.uptimeMillis() < deadline)
            device.executeShellCommand("ime enable $ime")
            device.executeShellCommand("ime set $ime")
            activityRule.scenario.onActivity { activity ->
                val field = activity.findViewById<EditText>(R.id.test_input)
                val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.restartInput(field)
                field.post { imm.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }
            }
            device.wait(Until.hasObject(By.desc("key-o")), SHOW_RETRY_MS)
        }
        device.waitForIdle()
        assertEquals("x ", fieldText())
    }

    @Test
    fun visualKeyBoundsUnchangedAfterTypingPrefix() {
        val before = ('a'..'z').associateWith { freshBounds(it.toString()) }

        typePrefix("tim")

        val after = ('a'..'z').associateWith { freshBounds(it.toString()) }
        for (letter in 'a'..'z') {
            assertEquals(
                "Visual bounds changed for key '$letter' after typing 'tim'",
                before.getValue(letter),
                after.getValue(letter),
            )
        }
    }

    @Test
    fun borderTapNearRExpandsToEAfterTim() {
        typePrefix("tim")
        waitForNextLetterModelReady()
        play(Finger(0, TAP_DURATION_MS, key("r", dx = -0.42f)))
        assertTyped("x time")
    }

    @Test
    fun centerTapOnRStaysRAfterTim() {
        typePrefix("tim")
        waitForNextLetterModelReady()
        play(Finger(0, TAP_DURATION_MS, key("r", dx = 0f)))
        assertTyped("x timr")
    }

    @Test
    fun passwordFieldDisablesDynamicSnapping() {
        // Ensure incognito wasn't left enabled so incognito_glyph confirms password reattach.
        val incognitoSelector = By.res(appPackage, "incognito_glyph")
        Assume.assumeFalse("Test expects incognito mode to be off", device.hasObject(incognitoSelector))

        var passwordField: EditText? = null
        activityRule.scenario.onActivity { activity ->
            val field = EditText(activity).apply {
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                isFocusableInTouchMode = true
            }
            activity.addContentView(field, ViewGroup.LayoutParams(200, 100))
            assertTrue("The password field could not receive focus", field.requestFocus())
            val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.restartInput(field)
            field.post { imm.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }
            passwordField = field
        }

        // Wait until the IME reattaches to the password field (incognito glyph becomes visible).
        val attachDeadline = SystemClock.uptimeMillis() + PASSWORD_ATTACH_TIMEOUT_MS
        var retryAt = SystemClock.uptimeMillis() + PASSWORD_RETRY_MS
        while (!device.hasObject(By.desc("key-o")) || !device.hasObject(incognitoSelector)) {
            val now = SystemClock.uptimeMillis()
            assertTrue("The keyboard did not attach to the password field", now < attachDeadline)
            if (now >= retryAt) {
                activityRule.scenario.onActivity { activity ->
                    val field = requireNotNull(passwordField)
                    field.requestFocus()
                    val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                    imm.restartInput(field)
                    field.post { imm.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }
                }
                retryAt = now + PASSWORD_RETRY_MS
            }
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        device.waitForIdle()
        SystemClock.sleep(SETTLE_MS)

        val readPasswordText: () -> String = {
            var text = ""
            activityRule.scenario.onActivity {
                text = requireNotNull(passwordField) { "Password field was not created" }.text.toString()
            }
            text
        }
        assertEquals("", readPasswordText())

        typePrefix("tim", initial = "", readText = readPasswordText)
        play(Finger(0, TAP_DURATION_MS, key("r", dx = -0.42f)))
        assertTyped("timr", readText = readPasswordText)
    }

    @Test
    fun backspaceAfterSnapSuppressesNextSnap() {
        typePrefix("tim")
        waitForNextLetterModelReady()
        play(Finger(0, TAP_DURATION_MS, key("r", dx = -0.42f)))
        assertTyped("x time")

        play(Finger(0, TAP_DURATION_MS, backspaceCenter()))
        assertTyped("x tim")

        play(Finger(0, TAP_DURATION_MS, key("r", dx = -0.42f)))
        assertTyped("x timr")
    }

    @Test
    fun longPressOnSnappedBorderShowsTargetPopup() {
        val expectedAccents = KeyPopupCatalog.popupsFor("e", uppercase = false)
        assertTrue("Expected non-empty popup catalog for 'e'", expectedAccents.isNotEmpty())
        val accentPattern = Pattern.compile(expectedAccents.joinToString("|") { Pattern.quote(it) })
        val popupSelector = By.text(accentPattern)

        typePrefix("tim")
        waitForNextLetterModelReady()
        val target = key("r", dx = -0.42f)
        val downTime = SystemClock.uptimeMillis()
        sendSingleTouch(MotionEvent.ACTION_DOWN, downTime, downTime, target)
        try {
            val popupShown = device.wait(Until.hasObject(popupSelector), POPUP_TIMEOUT_MS)
            assertTrue(
                "Long-pressing R's left edge after 'tim' did not show any 'e' accent popup from $expectedAccents",
                popupShown,
            )
            val remainingHold = LONG_PRESS_HOLD_MS - (SystemClock.uptimeMillis() - downTime)
            if (remainingHold > 0L) SystemClock.sleep(remainingHold)
        } finally {
            val upTime = SystemClock.uptimeMillis().coerceAtLeast(downTime + 1L)
            sendSingleTouch(MotionEvent.ACTION_UP, downTime, upTime, target)
        }

        assertTrue(
            "Accent popup did not dismiss after releasing finger",
            device.wait(Until.gone(popupSelector), POPUP_TIMEOUT_MS),
        )
        assertTyped("x time")
    }

    @Test
    fun swipeStartingNearBorderStillDecodesWord() {
        // Type a 2-letter prefix first and wait for NextLetterModel so the
        // border swipe actually exercises the active dynamic hit-target path.
        typePrefix("th")
        waitForSuggestion("the")
        play(Finger(0, 480, key("h", dx = 0.35f), key("e"), key("l"), key("o")))
        assertTyped("x th hello")
    }

    @Test
    fun talkBackTouchExplorationDisablesSnapping() {
        val am = instrumentation.targetContext.getSystemService(Context.ACCESSIBILITY_SERVICE)
            as AccessibilityManager
        val origTouchExploration = readSecureSetting(SETTING_TOUCH_EXPLORATION)
        val origAccessibilityEnabled = readSecureSetting(SETTING_ACCESSIBILITY_ENABLED)
        val origServices = readSecureSetting(SETTING_ENABLED_SERVICES)
        var modifiedSettings = false

        try {
            if (!am.isTouchExplorationEnabled) {
                val installedPackages = shell("pm list packages")
                val talkBackPackage = TALKBACK_PACKAGES.firstOrNull { pkg ->
                    installedPackages.lineSequence().any { it.trim() == "package:$pkg" }
                }
                Assume.assumeTrue(
                    "TalkBack is unavailable on this emulator/device; skipping touch-exploration test",
                    talkBackPackage != null,
                )

                val serviceComponent = "$talkBackPackage/com.google.android.marvin.talkback.TalkBackService"
                val nextServices = when {
                    origServices.isEmpty() || origServices == "null" -> serviceComponent
                    origServices.split(':').contains(serviceComponent) -> origServices
                    else -> "$origServices:$serviceComponent"
                }
                modifiedSettings = true
                // Note: UiDevice connects UiAutomation without FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES,
                // so images with TalkBack installed may still suppress touch exploration here and skip.
                val escapedServices = nextServices.replace("'", "'\\''")
                shell("settings put secure $SETTING_ENABLED_SERVICES '$escapedServices'")
                shell("settings put secure $SETTING_ACCESSIBILITY_ENABLED 1")
                shell("settings put secure $SETTING_TOUCH_EXPLORATION 1")

                val enabled = waitUntil(TOUCH_EXPLORATION_TIMEOUT_MS) {
                    am.isTouchExplorationEnabled &&
                        readSecureSetting(SETTING_TOUCH_EXPLORATION) == "1"
                }
                Assume.assumeTrue(
                    "Touch exploration could not be enabled via secure settings on this image",
                    enabled,
                )
            }

            // Re-notify the IME after enabling touch exploration.
            activityRule.scenario.onActivity { activity ->
                val field = activity.findViewById<EditText>(R.id.test_input)
                field.setText("x ")
                assertTrue("The test field could not receive focus", field.requestFocus())
                field.setSelection(field.text.length)
                val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.restartInput(field)
                field.post { imm.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }
            }
            assertTrue(
                "Keyboard did not stay visible with touch exploration enabled",
                device.wait(Until.hasObject(By.desc("key-o")), UI_TIMEOUT_MS),
            )
            device.waitForIdle()
            SystemClock.sleep(SETTLE_MS)

            typePrefix("tim")
            play(Finger(0, TAP_DURATION_MS, key("r", dx = -0.42f)))
            assertTyped("x timr")
        } finally {
            if (modifiedSettings) {
                restoreSecureSetting(SETTING_TOUCH_EXPLORATION, origTouchExploration)
                restoreSecureSetting(SETTING_ACCESSIBILITY_ENABLED, origAccessibilityEnabled)
                restoreSecureSetting(SETTING_ENABLED_SERVICES, origServices)
            }
        }
    }

    private class Point(val x: Float, val y: Float)

    /** One finger: down at [from] ms, along [path], up at [to] ms. */
    private class Finger(val from: Long, val to: Long, vararg val path: Point) {
        fun at(time: Long): Point {
            val lengths = path.toList().zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y) }
            var left = lengths.sum() * (time - from).coerceIn(0, to - from) / (to - from)
            for ((i, length) in lengths.withIndex()) {
                if (left <= length && length > 0f) {
                    val part = left / length
                    return Point(
                        path[i].x + (path[i + 1].x - path[i].x) * part,
                        path[i].y + (path[i + 1].y - path[i].y) * part,
                    )
                }
                left -= length
            }
            return path.last()
        }
    }

    /** A point on a key: its center, plus an offset measured in that key's own width. */
    private fun key(name: String, dx: Float = 0f, dy: Float = 0f): Point {
        val bounds = freshBounds(name)
        val width = bounds.width()
        return Point(bounds.exactCenterX() + dx * width, bounds.exactCenterY() + dy * width)
    }

    /**
     * Exact center of Backspace on row 3.
     * Row 3 weights in [KeyboardLayout]: SHIFT(1.4) + 7 letters(1.0) + BACKSPACE(1.4).
     * Backspace sits immediately right of 'm' with width 1.4 * m.width().
     */
    private fun backspaceCenter(): Point {
        val m = freshBounds("m")
        return Point(m.exactCenterX() + (0.5f + 0.7f) * m.width(), m.exactCenterY())
    }

    /** Queries a fresh, uncached copy of the key's visible bounds. */
    private fun freshBounds(name: String): Rect {
        val selector = By.desc("key-$name")
        val deadline = SystemClock.uptimeMillis() + UI_TIMEOUT_MS
        while (true) {
            try {
                val obj = device.findObject(selector)
                if (obj != null) return Rect(obj.visibleBounds)
            } catch (_: StaleObjectException) {
                // Retry below until deadline.
            }
            val remaining = deadline - SystemClock.uptimeMillis()
            check(remaining > 0L) { "No key $name after ${UI_TIMEOUT_MS}ms" }
            device.wait(Until.hasObject(selector), remaining.coerceAtMost(POLL_INTERVAL_MS * 4))
        }
    }

    /** Types [prefix] with well-spaced taps and waits until the text and IME state settle. */
    private fun typePrefix(
        prefix: String,
        initial: String = "x ",
        readText: () -> String = ::fieldText,
    ) {
        val fingers = prefix.mapIndexed { i, ch ->
            val start = i * TAP_STRIDE_MS
            Finger(start, start + TAP_DURATION_MS, key(ch.toString()))
        }
        play(*fingers.toTypedArray())
        assertTyped(initial + prefix, readText)
    }

    /** Sends the fingers' touches, reported every 8 ms, in real time. */
    private fun play(vararg fingers: Finger, onTime: (Long) -> Unit = {}) {
        val start = SystemClock.uptimeMillis() + 20
        val down = ArrayList<Int>()
        var downTime = 0L

        fun send(action: Int, time: Long) {
            SystemClock.sleep((start + time - SystemClock.uptimeMillis()).coerceAtLeast(0))
            val properties = down.map { id ->
                MotionEvent.PointerProperties().apply {
                    this.id = id
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }
            val coords = down.map { id ->
                val p = fingers[id].at(time)
                MotionEvent.PointerCoords().apply {
                    x = p.x
                    y = p.y
                    pressure = 1f
                    size = 1f
                }
            }
            val event = MotionEvent.obtain(
                downTime, start + time, action, down.size, properties.toTypedArray(), coords.toTypedArray(),
                0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
            )
            try {
                assertTrue("A touch was not delivered", instrumentation.uiAutomation.injectInputEvent(event, false))
            } finally {
                event.recycle()
            }
        }

        fun pointer(action: Int, index: Int) = action or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)

        val end = fingers.maxOf { it.to }
        for (time in 0..end) {
            fingers.forEachIndexed { id, finger ->
                if (time == finger.to) {
                    val index = down.indexOf(id)
                    send(
                        if (down.size == 1) MotionEvent.ACTION_UP else pointer(MotionEvent.ACTION_POINTER_UP, index),
                        time,
                    )
                    down.removeAt(index)
                }
            }
            fingers.forEachIndexed { id, finger ->
                if (time == finger.from) {
                    if (down.isEmpty()) downTime = start + time
                    down.add(id)
                    val index = down.lastIndex
                    send(
                        if (index == 0) MotionEvent.ACTION_DOWN else pointer(MotionEvent.ACTION_POINTER_DOWN, index),
                        time,
                    )
                }
            }
            if (time % 8 == 0L && down.isNotEmpty()) send(MotionEvent.ACTION_MOVE, time)
            onTime(time)
        }
    }

    private fun sendSingleTouch(action: Int, downTime: Long, eventTime: Long, point: Point) {
        val properties = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_FINGER
            },
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                x = point.x
                y = point.y
                pressure = 1f
                size = 1f
            },
        )
        val event = MotionEvent.obtain(
            downTime, eventTime, action, 1, properties, coords,
            0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        try {
            assertTrue("A touch was not delivered", instrumentation.uiAutomation.injectInputEvent(event, false))
        } finally {
            event.recycle()
        }
    }

    /** Waits for [expected], lets pending IME work settle, then checks nothing else changed. */
    private fun assertTyped(expected: String, readText: () -> String = ::fieldText) {
        val deadline = SystemClock.uptimeMillis() + TEXT_TIMEOUT_MS
        while (readText() != expected && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        SystemClock.sleep(SETTLE_MS)
        device.waitForIdle()
        assertEquals(expected, readText())
    }

    private fun fieldText(): String {
        var text = ""
        activityRule.scenario.onActivity { activity ->
            text = activity.findViewById<EditText>(R.id.test_input).text.toString()
        }
        return text
    }

    /**
     * suggestWorker is single-threaded and queues scheduleNextLetterModelBuild()
     * ahead of suggestionsTask in KeyboardController.init, so waiting for the
     * rank-1 suggestion guarantees NextLetterModel finished loading on slow CI.
     */
    private fun waitForNextLetterModelReady() = waitForSuggestion("time")

    private fun waitForSuggestion(word: String) {
        val selector = By.res(appPackage, "suggestion_row").hasDescendant(By.text(word))
        assertTrue(
            "Timed out waiting for suggestion '$word' (NextLetterModel / suggestWorker readiness)",
            device.wait(Until.hasObject(selector), MODEL_READY_TIMEOUT_MS),
        )
    }

    private fun waitUntil(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return true
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        return condition()
    }

    private fun readSecureSetting(name: String): String = shell("settings get secure $name")

    private fun restoreSecureSetting(name: String, original: String) {
        if (original.isEmpty() || original == "null") {
            shell("settings delete secure $name")
        } else {
            val escaped = original.replace("'", "'\\''")
            shell("settings put secure $name '$escaped'")
        }
    }

    private fun shell(command: String): String = device.executeShellCommand(command).trim()

    private companion object {
        const val IME_TIMEOUT_MS = 30_000L
        const val SHOW_RETRY_MS = 5_000L
        const val UI_TIMEOUT_MS = 5_000L
        const val TEXT_TIMEOUT_MS = 5_000L
        const val MODEL_READY_TIMEOUT_MS = 10_000L
        const val PASSWORD_ATTACH_TIMEOUT_MS = 10_000L
        const val PASSWORD_RETRY_MS = 2_000L
        const val POPUP_TIMEOUT_MS = 1_500L
        const val TOUCH_EXPLORATION_TIMEOUT_MS = 3_000L
        const val LONG_PRESS_HOLD_MS = 500L
        const val TAP_DURATION_MS = 60L
        const val TAP_STRIDE_MS = 140L
        const val SETTLE_MS = 400L
        const val POLL_INTERVAL_MS = 50L

        const val SETTING_TOUCH_EXPLORATION = "touch_exploration_enabled"
        const val SETTING_ACCESSIBILITY_ENABLED = "accessibility_enabled"
        const val SETTING_ENABLED_SERVICES = "enabled_accessibility_services"

        val TALKBACK_PACKAGES = listOf(
            "com.google.android.marvin.talkback",
            "com.android.talkback",
        )
    }
}
