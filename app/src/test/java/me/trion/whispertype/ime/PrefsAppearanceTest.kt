package me.trion.whispertype.ime

import me.trion.whispertype.util.parseLayoutPreset
import me.trion.whispertype.util.parseThemeMode
import org.junit.Assert.assertEquals
import org.junit.Test

class PrefsAppearanceTest {

    @Test
    fun `parseLayoutPreset round-trips all valid keys`() {
        for (preset in KeyboardLayoutPreset.values()) {
            assertEquals(preset, parseLayoutPreset(preset.key))
        }
        assertEquals(KeyboardLayoutPreset.CLASSIC, parseLayoutPreset("classic"))
        assertEquals(KeyboardLayoutPreset.STANDARD, parseLayoutPreset("standard"))
    }

    @Test
    fun `parseLayoutPreset falls back to classic for unknown blank or null`() {
        assertEquals(KeyboardLayoutPreset.CLASSIC, parseLayoutPreset(null))
        assertEquals(KeyboardLayoutPreset.CLASSIC, parseLayoutPreset(""))
        assertEquals(KeyboardLayoutPreset.CLASSIC, parseLayoutPreset("   "))
        assertEquals(KeyboardLayoutPreset.CLASSIC, parseLayoutPreset("STANDARD"))
        assertEquals(KeyboardLayoutPreset.CLASSIC, parseLayoutPreset("compact"))
    }

    @Test
    fun `parseThemeMode round-trips all valid keys`() {
        for (mode in KeyboardThemeMode.values()) {
            assertEquals(mode, parseThemeMode(mode.key))
        }
        assertEquals(KeyboardThemeMode.DARK, parseThemeMode("dark"))
        assertEquals(KeyboardThemeMode.LIGHT, parseThemeMode("light"))
        assertEquals(KeyboardThemeMode.SYSTEM, parseThemeMode("system"))
        assertEquals(KeyboardThemeMode.DYNAMIC, parseThemeMode("dynamic"))
    }

    @Test
    fun `parseThemeMode falls back to dark for unknown blank or null`() {
        assertEquals(KeyboardThemeMode.DARK, parseThemeMode(null))
        assertEquals(KeyboardThemeMode.DARK, parseThemeMode(""))
        assertEquals(KeyboardThemeMode.DARK, parseThemeMode("   "))
        assertEquals(KeyboardThemeMode.DARK, parseThemeMode("DARK"))
        assertEquals(KeyboardThemeMode.DARK, parseThemeMode("amoled"))
    }
}
