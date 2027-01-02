package me.trion.whispertype.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PresetPopupAndHintTest {

    private val expectedTopRowDigits = mapOf(
        "q" to "1",
        "w" to "2",
        "e" to "3",
        "r" to "4",
        "t" to "5",
        "y" to "6",
        "u" to "7",
        "i" to "8",
        "o" to "9",
        "p" to "0",
    )

    @Test
    fun `digitHintFor maps top row q through p case-insensitively`() {
        expectedTopRowDigits.forEach { (letter, digit) ->
            assertEquals(digit, KeyPopupCatalog.digitHintFor(letter))
            assertEquals(digit, KeyPopupCatalog.digitHintFor(letter.uppercase()))
        }
        for (other in listOf("a", "s", "l", "z", "m", "1", " ", "")) {
            assertNull("unexpected digit hint for '$other'", KeyPopupCatalog.digitHintFor(other))
        }
    }

    @Test
    fun `standard preset prepends digit before lowercase and uppercase accents`() {
        assertEquals(
            listOf("1"),
            KeyPopupCatalog.resolvePresetPopups(
                label = "q",
                type = KeyType.CHAR,
                basePopups = emptyList(),
                uppercase = false,
                preset = KeyboardLayoutPreset.STANDARD,
                emojiSearchActive = false,
            ),
        )
        assertEquals(
            listOf("1"),
            KeyPopupCatalog.resolvePresetPopups(
                label = "q",
                type = KeyType.CHAR,
                basePopups = emptyList(),
                uppercase = true,
                preset = KeyboardLayoutPreset.STANDARD,
                emojiSearchActive = false,
            ),
        )
        val eBase = KeyPopupCatalog.popupsFor("e")
        assertEquals(
            listOf("3") + eBase,
            KeyPopupCatalog.resolvePresetPopups(
                label = "e",
                type = KeyType.CHAR,
                basePopups = eBase,
                uppercase = false,
                preset = KeyboardLayoutPreset.STANDARD,
                emojiSearchActive = false,
            ),
        )
        assertEquals(
            listOf("3") + KeyPopupCatalog.popupsFor("e", uppercase = true),
            KeyPopupCatalog.resolvePresetPopups(
                label = "e",
                type = KeyType.CHAR,
                basePopups = eBase,
                uppercase = true,
                preset = KeyboardLayoutPreset.STANDARD,
                emojiSearchActive = false,
            ),
        )
        val aBase = KeyPopupCatalog.popupsFor("a")
        assertEquals(
            aBase,
            KeyPopupCatalog.resolvePresetPopups(
                label = "a",
                type = KeyType.CHAR,
                basePopups = aBase,
                uppercase = false,
                preset = KeyboardLayoutPreset.STANDARD,
                emojiSearchActive = false,
            ),
        )
        assertEquals(
            KeyPopupCatalog.popupsFor("a", uppercase = true),
            KeyPopupCatalog.resolvePresetPopups(
                label = "a",
                type = KeyType.CHAR,
                basePopups = aBase,
                uppercase = true,
                preset = KeyboardLayoutPreset.STANDARD,
                emojiSearchActive = false,
            ),
        )
    }

    @Test
    fun `classic preset keeps base popups without prepending digits`() {
        assertTrue(
            KeyPopupCatalog.resolvePresetPopups(
                label = "q",
                type = KeyType.CHAR,
                basePopups = emptyList(),
                uppercase = false,
                preset = KeyboardLayoutPreset.CLASSIC,
                emojiSearchActive = false,
            ).isEmpty(),
        )
        val eBase = KeyPopupCatalog.popupsFor("e")
        assertEquals(
            eBase,
            KeyPopupCatalog.resolvePresetPopups(
                label = "e",
                type = KeyType.CHAR,
                basePopups = eBase,
                uppercase = false,
                preset = KeyboardLayoutPreset.CLASSIC,
                emojiSearchActive = false,
            ),
        )
        assertEquals(
            KeyPopupCatalog.popupsFor("e", uppercase = true),
            KeyPopupCatalog.resolvePresetPopups(
                label = "e",
                type = KeyType.CHAR,
                basePopups = eBase,
                uppercase = true,
                preset = KeyboardLayoutPreset.CLASSIC,
                emojiSearchActive = false,
            ),
        )
    }

    @Test
    fun `emoji search suppresses hints and popups in both presets`() {
        for (preset in KeyboardLayoutPreset.values()) {
            for (uppercase in listOf(false, true)) {
                assertTrue(
                    KeyPopupCatalog.resolvePresetPopups(
                        label = "q",
                        type = KeyType.CHAR,
                        basePopups = emptyList(),
                        uppercase = uppercase,
                        preset = preset,
                        emojiSearchActive = true,
                    ).isEmpty(),
                )
                assertTrue(
                    KeyPopupCatalog.resolvePresetPopups(
                        label = "e",
                        type = KeyType.CHAR,
                        basePopups = KeyPopupCatalog.popupsFor("e"),
                        uppercase = uppercase,
                        preset = preset,
                        emojiSearchActive = true,
                    ).isEmpty(),
                )
                assertTrue(
                    KeyPopupCatalog.resolvePresetPopups(
                        label = "space",
                        type = KeyType.SPACE,
                        basePopups = KeyPopupCatalog.popupsFor(" "),
                        uppercase = uppercase,
                        preset = preset,
                        emojiSearchActive = true,
                    ).isEmpty(),
                )
            }
        }
        assertTrue(
            KeyboardLayout.emojiSearchRows(KeyboardLayoutPreset.STANDARD)
                .flatten()
                .all { it.hint.isEmpty() },
        )
    }

    @Test
    fun `non-char keys never receive digit hints`() {
        val spaceBase = KeyPopupCatalog.popupsFor(" ")
        assertEquals(
            spaceBase,
            KeyPopupCatalog.resolvePresetPopups(
                label = "space",
                type = KeyType.SPACE,
                basePopups = spaceBase,
                uppercase = false,
                preset = KeyboardLayoutPreset.STANDARD,
                emojiSearchActive = false,
            ),
        )
        assertTrue(
            KeyPopupCatalog.resolvePresetPopups(
                label = "q",
                type = KeyType.ENTER,
                basePopups = emptyList(),
                uppercase = false,
                preset = KeyboardLayoutPreset.STANDARD,
                emojiSearchActive = false,
            ).isEmpty(),
        )
    }
}
