package me.trion.whispertype.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardThemeTest {

    @Test
    fun `dark palette meets wcag contrast requirements`() {
        val p = KeyboardPalette.DARK
        assertTextContrast("dark onKey/keyBg", p.onKey, p.keyBg)
        assertTextContrast("dark onKey/keyBgPressed", p.onKey, p.keyBgPressed)
        assertTextContrast("dark onKey/statusBarBg", p.onKey, p.statusBarBg)
        assertTextContrast("dark onKey/keyboardBg", p.onKey, p.keyboardBg)
        assertTextContrast("dark onKey/popupBg", p.onKey, p.popupBg)
        assertTextContrast("dark onKeySecondary/statusBarBg", p.onKeySecondary, p.statusBarBg)
        assertTextContrast("dark onKeySecondary/keyboardBg", p.onKeySecondary, p.keyboardBg)
        assertTextContrast("dark onSpecial/keySpecialBg", p.onSpecial, p.keySpecialBg)
        assertTextContrast("dark onSpecial/keySpecialBgPressed", p.onSpecial, p.keySpecialBgPressed)
        assertTextContrast("dark hintText/keyBg", p.hintText, p.keyBg)
        assertTextContrast("dark statusWarn/statusBarBg", p.statusWarn, p.statusBarBg)
        assertTextContrast("dark statusWarn/keyboardBg", p.statusWarn, p.keyboardBg)
        assertTextContrast("dark onAction/popupSelectedBg", p.onAction, p.popupSelectedBg)
        assertTextContrast("dark onAction/selectionHighlight", p.onAction, p.selectionHighlight)
        assertIconContrast("dark onAction/actionBg", p.onAction, p.actionBg)
        assertIconContrast("dark onAction/actionBgPressed", p.onAction, p.actionBgPressed)
        assertIconContrast("dark onMic/micBg", p.onMic, p.micBg)
        assertIconContrast("dark onMic/micBgPressed", p.onMic, p.micBgPressed)
        assertIconContrast("dark onMicActive/micActiveBg", p.onMicActive, p.micActiveBg)
    }

    @Test
    fun `light palette meets wcag contrast requirements`() {
        val p = KeyboardPalette.LIGHT
        assertTextContrast("light onKey/keyBg", p.onKey, p.keyBg)
        assertTextContrast("light onKey/keyBgPressed", p.onKey, p.keyBgPressed)
        assertTextContrast("light onKey/statusBarBg", p.onKey, p.statusBarBg)
        assertTextContrast("light onKey/keyboardBg", p.onKey, p.keyboardBg)
        assertTextContrast("light onKey/popupBg", p.onKey, p.popupBg)
        assertTextContrast("light onKeySecondary/statusBarBg", p.onKeySecondary, p.statusBarBg)
        assertTextContrast("light onKeySecondary/keyboardBg", p.onKeySecondary, p.keyboardBg)
        assertTextContrast("light onSpecial/keySpecialBg", p.onSpecial, p.keySpecialBg)
        assertTextContrast("light onSpecial/keySpecialBgPressed", p.onSpecial, p.keySpecialBgPressed)
        assertTextContrast("light hintText/keyBg", p.hintText, p.keyBg)
        assertTextContrast("light hintText/keyBgPressed", p.hintText, p.keyBgPressed)
        assertTextContrast("light statusWarn/statusBarBg", p.statusWarn, p.statusBarBg)
        assertTextContrast("light statusWarn/keyboardBg", p.statusWarn, p.keyboardBg)
        assertTextContrast("light onAction/popupSelectedBg", p.onAction, p.popupSelectedBg)
        assertTextContrast("light onAction/selectionHighlight", p.onAction, p.selectionHighlight)
        assertIconContrast("light onAction/actionBg", p.onAction, p.actionBg)
        assertIconContrast("light onAction/actionBgPressed", p.onAction, p.actionBgPressed)
        assertIconContrast("light onMic/micBg", p.onMic, p.micBg)
        assertIconContrast("light onMic/micBgPressed", p.onMic, p.micBgPressed)
        assertIconContrast("light onMicActive/micActiveBg", p.onMicActive, p.micActiveBg)
    }

    @Test
    fun `resolveMode handles explicit system and dynamic across api levels`() {
        for (sdk in listOf(26, 30, 31, 35)) {
            for (night in listOf(false, true)) {
                assertEquals(
                    KeyboardThemeMode.DARK,
                    KeyboardPalette.resolveMode(KeyboardThemeMode.DARK, night, sdk),
                )
                assertEquals(
                    KeyboardThemeMode.LIGHT,
                    KeyboardPalette.resolveMode(KeyboardThemeMode.LIGHT, night, sdk),
                )
                assertEquals(
                    if (night) KeyboardThemeMode.DARK else KeyboardThemeMode.LIGHT,
                    KeyboardPalette.resolveMode(KeyboardThemeMode.SYSTEM, night, sdk),
                )
            }
        }

        for (sdk in 26..30) {
            assertEquals(
                KeyboardThemeMode.LIGHT,
                KeyboardPalette.resolveMode(KeyboardThemeMode.DYNAMIC, isNightMode = false, sdkInt = sdk),
            )
            assertEquals(
                KeyboardThemeMode.DARK,
                KeyboardPalette.resolveMode(KeyboardThemeMode.DYNAMIC, isNightMode = true, sdkInt = sdk),
            )
        }
        for (sdk in 31..35) {
            assertEquals(
                KeyboardThemeMode.DYNAMIC,
                KeyboardPalette.resolveMode(KeyboardThemeMode.DYNAMIC, isNightMode = false, sdkInt = sdk),
            )
            assertEquals(
                KeyboardThemeMode.DYNAMIC,
                KeyboardPalette.resolveMode(KeyboardThemeMode.DYNAMIC, isNightMode = true, sdkInt = sdk),
            )
        }
    }

    @Test
    fun `isLightNavBar matches palette polarity`() {
        assertFalse(KeyboardPalette.DARK.isLightNavBar)
        assertTrue(KeyboardPalette.LIGHT.isLightNavBar)
    }

    @Test
    fun `contrastRatio and pickContrastingText behave as specified`() {
        val black = 0xFF000000.toInt()
        val white = 0xFFFFFFFF.toInt()
        assertEquals(21.0, KeyboardPalette.contrastRatio(black, white), 0.05)
        assertEquals(
            KeyboardPalette.contrastRatio(black, white),
            KeyboardPalette.contrastRatio(white, black),
            0.0001,
        )
        assertEquals(1.0, KeyboardPalette.contrastRatio(white, white), 0.0001)
        assertEquals(0xFF1A1C1E.toInt(), KeyboardPalette.pickContrastingText(white))
        assertEquals(white, KeyboardPalette.pickContrastingText(0xFF1C1C1E.toInt()))
    }

    private fun assertTextContrast(label: String, fg: Int, bg: Int) {
        val ratio = KeyboardPalette.contrastRatio(fg, bg)
        assertTrue("$label contrast $ratio < 4.5", ratio >= 4.5)
    }

    private fun assertIconContrast(label: String, fg: Int, bg: Int) {
        val ratio = KeyboardPalette.contrastRatio(fg, bg)
        assertTrue("$label contrast $ratio < 3.0", ratio >= 3.0)
    }
}
