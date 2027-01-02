package me.trion.whispertype.ime

import android.content.Context
import android.graphics.Rect
import android.os.SystemClock
import android.text.InputType
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.StaleObjectException
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import me.trion.whispertype.R
import me.trion.whispertype.settings.SetupActivity
import me.trion.whispertype.util.Prefs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs
import kotlin.math.roundToInt

@RunWith(AndroidJUnit4::class)
class OptionalLayoutAndThemeIntegrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val targetContext = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private lateinit var prefs: Prefs
    private lateinit var savedPreset: KeyboardLayoutPreset
    private lateinit var savedTheme: KeyboardThemeMode

    @get:Rule
    val activityRule = ActivityScenarioRule(SetupActivity::class.java)

    @Before
    fun savePrefsAndShowKeyboard() {
        prefs = Prefs(targetContext)
        savedPreset = prefs.layoutPreset
        savedTheme = prefs.themeMode
        prepareFieldAndShowKeyboard(text = "x ")
    }

    @After
    fun restorePrefs() {
        prefs.layoutPreset = savedPreset
        prefs.themeMode = savedTheme
    }

    @Test
    fun defaultIsClassicDarkWithMicKeyOnBottomRow() {
        assertEquals(KeyboardLayoutPreset.CLASSIC, prefs.layoutPreset)
        assertEquals(KeyboardThemeMode.DARK, prefs.themeMode)
        assertTrue(
            "CLASSIC should keep toolbar mic hidden",
            device.wait(Until.gone(By.res(APP_PACKAGE, "btn_mic_toolbar")), UI_TIMEOUT_MS),
        )
        assertTrue(
            "CLASSIC should expose bottom-row mic key",
            device.wait(Until.hasObject(By.desc("key-mic")), UI_TIMEOUT_MS),
        )
        val qBounds = waitForObject(By.desc("key-q"), UI_TIMEOUT_MS, "Missing key-q").visibleBounds
        val aBounds = waitForObject(By.desc("key-a"), UI_TIMEOUT_MS, "Missing key-a").visibleBounds
        assertTrue(
            "CLASSIC row2 should stay unstaggered (a=$aBounds, q=$qBounds)",
            abs(aBounds.left - qBounds.left) <= 8,
        )
    }

    @Test
    fun standardDarkStaggersRow2CentersSpaceShowsToolbarMicAndRoutesEdges() {
        applyAppearance(KeyboardLayoutPreset.STANDARD, KeyboardThemeMode.DARK, text = "x ")

        val rootBounds = waitForObject(
            By.res(APP_PACKAGE, "keyboard_root"),
            UI_TIMEOUT_MS,
            "Missing keyboard_root",
        ).visibleBounds
        val row2Bounds = waitForObject(
            By.res(APP_PACKAGE, "row2"),
            UI_TIMEOUT_MS,
            "Missing row2",
        ).visibleBounds
        val qKey = waitForObject(By.desc("key-q"), UI_TIMEOUT_MS, "Missing key-q")
        val qBounds = qKey.visibleBounds
        val aBounds = waitForObject(By.desc("key-a"), UI_TIMEOUT_MS, "Missing key-a").visibleBounds
        val lBounds = waitForObject(By.desc("key-l"), UI_TIMEOUT_MS, "Missing key-l").visibleBounds
        val spaceBounds = waitForObject(By.desc("key-space"), UI_TIMEOUT_MS, "Missing key-space").visibleBounds

        assertEquals("HintKeyButton must keep pure Button.text without digit hint", "q", qKey.text)
        assertTrue(
            "STANDARD should show toolbar mic",
            device.hasObject(By.res(APP_PACKAGE, "btn_mic_toolbar")),
        )
        assertFalse(
            "STANDARD should remove bottom-row mic key",
            device.hasObject(By.desc("key-mic")),
        )

        val stagger = aBounds.left - qBounds.left
        assertTrue(
            "STANDARD row2 should stagger ~0.5u (stagger=$stagger, qWidth=${qBounds.width()})",
            stagger >= qBounds.width() * 0.3f && stagger <= qBounds.width() * 0.7f,
        )
        assertTrue(
            "STANDARD space bar should be centered (space=$spaceBounds, root=$rootBounds)",
            abs(spaceBounds.exactCenterX() - rootBounds.exactCenterX()) <= rootBounds.width() * 0.03f,
        )

        edgeTapRow2LeftAndRight(row2Bounds, aBounds, lBounds, expectedAfter = "x al")
    }

    @Test
    fun standardDarkEdgeTapsWorkInPasswordField() {
        applyAppearance(
            preset = KeyboardLayoutPreset.STANDARD,
            theme = KeyboardThemeMode.DARK,
            text = "",
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
        )
        awaitKeyLabel("a", "a", "Password field should keep keys lowercase")

        val row2Bounds = waitForObject(
            By.res(APP_PACKAGE, "row2"),
            UI_TIMEOUT_MS,
            "Missing row2 in password field",
        ).visibleBounds
        val aBounds = waitForObject(By.desc("key-a"), UI_TIMEOUT_MS, "Missing key-a").visibleBounds
        val lBounds = waitForObject(By.desc("key-l"), UI_TIMEOUT_MS, "Missing key-l").visibleBounds

        edgeTapRow2LeftAndRight(row2Bounds, aBounds, lBounds, expectedAfter = "al")
    }

    @Test
    fun standardDarkLongPressQAtSentenceStartShowsDigitOne() {
        applyAppearance(KeyboardLayoutPreset.STANDARD, KeyboardThemeMode.DARK, text = "")
        awaitKeyLabel("q", "Q", "Empty sentence-start field should capitalize Q")

        val key = waitForObject(By.desc("key-q"), UI_TIMEOUT_MS, "Missing key-q")
        val bounds = key.visibleBounds
        val x = bounds.centerX()
        val y = bounds.centerY()
        executeImeCommand("input motionevent DOWN $x $y")

        waitForObject(
            By.pkg(APP_PACKAGE).text("1"),
            UI_TIMEOUT_MS,
            "Long-pressing Q at sentence start in STANDARD should show digit popup '1'",
        )

        executeImeCommand("input motionevent UP $x $y")
        awaitFieldText("Q", "Releasing long-press without sliding should keep 'Q'")
    }

    @Test
    fun standardDarkEmojiSearchSuppressesHintsToolbarMicAndDigitPopup() {
        applyAppearance(KeyboardLayoutPreset.STANDARD, KeyboardThemeMode.DARK, text = "")

        clickResource("btn_emoji_strip", "Missing toolbar emoji button")
        clickResource("emoji_search_entry", "Missing emoji search entry")

        assertTrue(
            "Toolbar mic must hide during emoji search",
            device.wait(Until.gone(By.res(APP_PACKAGE, "btn_mic_toolbar")), UI_TIMEOUT_MS),
        )
        val qKey = waitForObject(
            By.desc("emoji-search-key-q"),
            UI_TIMEOUT_MS,
            "Missing emoji-search-key-q",
        )
        assertEquals("Emoji search key-q text must remain pure 'q'", "q", qKey.text)

        val bounds = qKey.visibleBounds
        val x = bounds.centerX()
        val y = bounds.centerY()
        executeImeCommand("input motionevent DOWN $x $y")
        SystemClock.sleep(500L)
        assertFalse(
            "Emoji search must suppress digit popup '1'",
            device.hasObject(By.pkg(APP_PACKAGE).text("1")),
        )
        executeImeCommand("input motionevent UP $x $y")

        awaitResourceText("emoji_search_query", "q", "Emoji search query did not record 'q'")
        assertEquals("Emoji search leaked text into host field", "", readFieldText())
    }

    @Test
    fun standardLightLiveSwitchStaysAliveAndTypes() {
        applyAppearance(KeyboardLayoutPreset.STANDARD, KeyboardThemeMode.DARK, text = "x ")
        assertTrue(device.hasObject(By.res(APP_PACKAGE, "btn_mic_toolbar")))

        prefs.themeMode = KeyboardThemeMode.LIGHT
        requestKeyboard()
        device.waitForIdle()

        assertTrue(
            "Keyboard root missing after live switch to STANDARD+LIGHT",
            device.wait(Until.hasObject(By.res(APP_PACKAGE, "keyboard_root")), UI_TIMEOUT_MS),
        )
        assertTrue(
            "Toolbar mic missing after live switch to STANDARD+LIGHT",
            device.wait(Until.hasObject(By.res(APP_PACKAGE, "btn_mic_toolbar")), UI_TIMEOUT_MS),
        )
        clickObject(By.desc("key-q"), UI_TIMEOUT_MS, "Missing key-q after live switch to LIGHT")
        awaitFieldText("x q", "Typing after live switch to STANDARD+LIGHT failed")
    }

    private fun edgeTapRow2LeftAndRight(
        row2Bounds: Rect,
        aBounds: Rect,
        lBounds: Rect,
        expectedAfter: String,
    ) {
        val density = targetContext.resources.displayMetrics.density
        val maxMarginPx = (24f * density).roundToInt()
        val leftBand = minOf((aBounds.left - row2Bounds.left).coerceAtLeast(0), maxMarginPx)
        val rightBand = minOf((row2Bounds.right - lBounds.right).coerceAtLeast(0), maxMarginPx)
        assertTrue("Expected left gutter on row2 (a=$aBounds, row2=$row2Bounds)", leftBand > 0)
        assertTrue("Expected right gutter on row2 (l=$lBounds, row2=$row2Bounds)", rightBand > 0)

        val leftX = aBounds.left - (leftBand / 2).coerceAtLeast(1)
        val rightX = lBounds.right + (rightBand / 2)
        assertTrue("Left edge tap failed at ($leftX, ${aBounds.centerY()})", device.click(leftX, aBounds.centerY()))
        awaitFieldText(expectedAfter.dropLast(1), "Left 0.5u edge tap did not route to 'a'")
        assertTrue("Right edge tap failed at ($rightX, ${lBounds.centerY()})", device.click(rightX, lBounds.centerY()))
        awaitFieldText(expectedAfter, "Right 0.5u edge tap did not route to 'l'")
    }

    private fun applyAppearance(
        preset: KeyboardLayoutPreset,
        theme: KeyboardThemeMode,
        text: String,
        inputType: Int? = null,
    ) {
        prefs.layoutPreset = preset
        prefs.themeMode = theme
        prepareFieldAndShowKeyboard(text = text, inputType = inputType)
        if (preset == KeyboardLayoutPreset.STANDARD) {
            assertTrue(
                "Expected STANDARD toolbar mic after applying appearance",
                device.wait(Until.hasObject(By.res(APP_PACKAGE, "btn_mic_toolbar")), UI_TIMEOUT_MS),
            )
        }
    }

    private fun prepareFieldAndShowKeyboard(text: String, inputType: Int? = null) {
        executeImeCommand("ime enable $IME_COMPONENT")
        executeImeCommand("ime set $IME_COMPONENT")

        activityRule.scenario.onActivity { activity ->
            val field = activity.findViewById<EditText>(R.id.test_input)
            if (inputType != null) field.inputType = inputType
            field.clearFocus()
            field.setText(text)
            assertTrue("SetupActivity test field could not receive focus", field.requestFocus())
            field.setSelection(field.text.length)
        }

        val deadline = SystemClock.uptimeMillis() + IME_TIMEOUT_MS
        var rebindAt = SystemClock.uptimeMillis() + REBIND_AFTER_MS
        while (!device.hasObject(By.res(APP_PACKAGE, "keyboard_root"))) {
            val now = SystemClock.uptimeMillis()
            if (now >= deadline) {
                throw AssertionError("WhisperType IME did not appear after ${IME_TIMEOUT_MS}ms")
            }
            if (now >= rebindAt) {
                executeImeCommand("ime enable $IME_COMPONENT")
                executeImeCommand("ime set $IME_COMPONENT")
                rebindAt = now + REBIND_AFTER_MS
            }
            requestKeyboard()
            device.wait(Until.hasObject(By.res(APP_PACKAGE, "keyboard_root")), SHOW_RETRY_MS)
        }
        requestKeyboard()
        device.waitForIdle()
        assertEquals(text, readFieldText())
    }

    private fun requestKeyboard() {
        activityRule.scenario.onActivity { activity ->
            val field = activity.findViewById<EditText>(R.id.test_input)
            val imm = activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.restartInput(field)
            field.post { imm.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }
        }
    }

    private fun awaitKeyLabel(key: String, expected: String, failureContext: String) {
        val selector = By.desc("key-$key")
        val deadline = SystemClock.uptimeMillis() + UI_TIMEOUT_MS
        var actual: String? = null
        while (SystemClock.uptimeMillis() < deadline) {
            actual = try {
                device.findObject(selector)?.text
            } catch (_: StaleObjectException) {
                null
            }
            if (actual == expected) return
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        throw AssertionError("$failureContext: key '$key' showed '$actual', expected '$expected'")
    }

    private fun clickResource(resourceName: String, failureContext: String) {
        clickObject(
            By.res(APP_PACKAGE, resourceName),
            UI_TIMEOUT_MS,
            "$failureContext (missing resource '$resourceName')",
        )
    }

    private fun clickObject(selector: BySelector, timeoutMs: Long, failureMessage: String) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (true) {
            val remaining = (deadline - SystemClock.uptimeMillis()).coerceAtLeast(POLL_INTERVAL_MS)
            try {
                waitForObject(selector, remaining, failureMessage).click()
                return
            } catch (e: StaleObjectException) {
                if (SystemClock.uptimeMillis() >= deadline) throw e
            }
        }
    }

    private fun waitForObject(
        selector: BySelector,
        timeoutMs: Long,
        failureMessage: String,
    ): UiObject2 = device.wait(Until.findObject(selector), timeoutMs)
        ?: throw AssertionError("$failureMessage after ${timeoutMs}ms")

    private fun awaitResourceText(resourceName: String, expected: String, failureContext: String) {
        val selector = By.res(APP_PACKAGE, resourceName)
        waitForObject(selector, UI_TIMEOUT_MS, "$failureContext (missing resource '$resourceName')")
        val deadline = SystemClock.uptimeMillis() + UI_TIMEOUT_MS
        var actual: String? = null
        while (SystemClock.uptimeMillis() < deadline) {
            actual = try {
                device.findObject(selector)?.text
            } catch (_: StaleObjectException) {
                null
            }
            if (actual == expected) return
            SystemClock.sleep(POLL_INTERVAL_MS)
        }
        throw AssertionError("$failureContext: expected '$expected', last observed '$actual'")
    }

    private fun awaitFieldText(expected: String, failureContext: String) {
        val deadline = SystemClock.uptimeMillis() + UI_TIMEOUT_MS
        var actual = readFieldText()
        while (actual != expected && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(POLL_INTERVAL_MS)
            actual = readFieldText()
        }
        assertEquals("$failureContext; last observed host text was '$actual'", expected, actual)
    }

    private fun readFieldText(): String {
        var text = ""
        activityRule.scenario.onActivity { activity ->
            text = activity.findViewById<EditText>(R.id.test_input).text.toString()
        }
        return text
    }

    private fun executeImeCommand(command: String) {
        val output = device.executeShellCommand(command).trim()
        if (output.contains("error", ignoreCase = true)) {
            throw AssertionError("Shell command '$command' failed: $output")
        }
    }

    private companion object {
        val APP_PACKAGE: String =
            InstrumentationRegistry.getInstrumentation().targetContext.packageName
        val IME_COMPONENT = "$APP_PACKAGE/${WhisperKeyboardService::class.java.name}"
        const val POLL_INTERVAL_MS = 50L
        const val UI_TIMEOUT_MS = 5_000L
        const val IME_TIMEOUT_MS = 30_000L
        const val SHOW_RETRY_MS = 2_000L
        const val REBIND_AFTER_MS = 5_000L
    }
}
