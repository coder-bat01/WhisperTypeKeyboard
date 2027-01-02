package me.trion.whispertype.ime

import org.junit.Assert.*
import org.junit.Test

class KeyboardLayoutTest {

    @Test
    fun `letters starts with qwerty not a digit row`() {
        val letters = KeyboardLayout.letters
        assertEquals(4, letters.size)
        assertEquals("q", letters[0].first().label)
        assertTrue(letters.none { row -> row.any { it.label == "1" } })
    }

    @Test
    fun `every mode bottom row has mic space enter and no globe`() {
        val modes = listOf(
            KeyboardLayout.letters,
            KeyboardLayout.numbers,
            KeyboardLayout.symbols,
            KeyboardLayout.emoji
        )
        modes.forEach { rows ->
            val bottom = rows.last()
            assertTrue(bottom.none { it.label == "🌐" })
            assertTrue(bottom.any { it.type == KeyType.MIC })
            assertTrue(bottom.any { it.type == KeyType.SPACE })
            assertTrue(bottom.any { it.type == KeyType.ENTER })
        }
    }

    @Test
    fun `letter e carries accent popups from the catalog`() {
        val e = KeyboardLayout.letters[0].first { it.label == "e" }
        assertEquals(KeyPopupCatalog.popupsFor("e"), e.popupLabels)
    }

    @Test
    fun `emoji search has popup free qwerty and local actions`() {
        val rows = KeyboardLayout.emojiSearch

        assertEquals(listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p"), rows[0].map { it.label })
        assertEquals(listOf("a", "s", "d", "f", "g", "h", "j", "k", "l"), rows[1].map { it.label })
        assertEquals(listOf("z", "x", "c", "v", "b", "n", "m"), rows[2].filter { it.type == KeyType.CHAR }.map { it.label })
        assertTrue(rows[2].any { it.type == KeyType.BACKSPACE })

        val bottom = rows.last()
        assertTrue(bottom.any { it.type == KeyType.SPACE })
        assertTrue(bottom.any { it.type == KeyType.MODE_EMOJI })
        assertTrue(bottom.any { it.type == KeyType.MODE_ABC })

        val queryKeys = rows.flatten().filter { it.type == KeyType.CHAR || it.type == KeyType.SPACE }
        assertTrue(queryKeys.isNotEmpty())
        assertTrue(queryKeys.all { it.popupLabels.isEmpty() })
    }

    @Test
    fun `numbers layer has the digit row`() {
        assertEquals(4, KeyboardLayout.numbers.size)
        assertEquals(listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"), KeyboardLayout.numbers[0].map { it.label })
        assertEquals(4, KeyboardLayout.symbols.size)
        assertEquals(4, KeyboardLayout.emoji.size)
    }

    @Test
    fun `symbols layer has angle brackets`() {
        val labels = KeyboardLayout.symbols.flatten().map { it.label }
        assertTrue("<" in labels)
        assertTrue(">" in labels)
    }

    @Test
    fun `parentheses long press to angle brackets`() {
        assertEquals("<", KeyPopupCatalog.popupsFor("(").first())
        assertEquals(">", KeyPopupCatalog.popupsFor(")").first())
    }

    @Test
    fun `standard letters rows sum to 10 units with top-row digit hints`() {
        val rows = KeyboardLayout.rowsFor(KeyboardLayout.Mode.LETTERS, KeyboardLayoutPreset.STANDARD)
        assertEquals(4, rows.size)
        assertEquals(10.0, rows[0].sumOf { it.weight.toDouble() }, 0.001)
        assertEquals(9.0, rows[1].sumOf { it.weight.toDouble() }, 0.001)
        assertEquals(0.05f, KeyboardMetrics.STANDARD.row2SideInsetFraction, 0.0001f)
        assertEquals(10.0, rows[2].sumOf { it.weight.toDouble() }, 0.001)
        assertEquals(10.0, rows[3].sumOf { it.weight.toDouble() }, 0.001)
        assertEquals(
            listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0"),
            rows[0].map { it.hint },
        )
        assertTrue(KeyboardLayout.letters[0].all { it.hint.isEmpty() })
    }

    @Test
    fun `standard bottom rows omit mic and sum to 10 units`() {
        val modes = listOf(
            KeyboardLayout.Mode.LETTERS,
            KeyboardLayout.Mode.NUMBERS,
            KeyboardLayout.Mode.SYMBOLS,
            KeyboardLayout.Mode.EMOJI,
        )
        modes.forEach { mode ->
            val bottom = KeyboardLayout.rowsFor(mode, KeyboardLayoutPreset.STANDARD).last()
            assertTrue("$mode should not have MIC on row4", bottom.none { it.type == KeyType.MIC })
            assertTrue("$mode should not have globe", bottom.none { it.label == "🌐" })
            assertTrue("$mode should keep SPACE", bottom.any { it.type == KeyType.SPACE })
            assertTrue("$mode should keep ENTER", bottom.any { it.type == KeyType.ENTER })
            assertEquals("$mode bottom row sum", 10.0, bottom.sumOf { it.weight.toDouble() }, 0.001)
        }
    }

    @Test
    fun `standard emoji search keeps mode emoji and offsets row3 cleanly`() {
        val rows = KeyboardLayout.emojiSearchRows(KeyboardLayoutPreset.STANDARD)
        assertEquals(4, rows.size)
        assertEquals(10.0, rows[0].sumOf { it.weight.toDouble() }, 0.001)
        assertEquals(9.0, rows[1].sumOf { it.weight.toDouble() }, 0.001)
        assertEquals(0.15f, KeyboardMetrics.STANDARD.emojiSearchLeftInsetFraction, 0.0001f)
        assertEquals(8.5, rows[2].sumOf { it.weight.toDouble() }, 0.001)
        assertEquals(10.0, rows[3].sumOf { it.weight.toDouble() }, 0.001)

        val bottom = rows.last()
        assertTrue(bottom.any { it.type == KeyType.MODE_ABC })
        assertTrue(bottom.any { it.type == KeyType.MODE_EMOJI })
        assertTrue(bottom.any { it.type == KeyType.SPACE })

        val queryKeys = rows.flatten().filter { it.type == KeyType.CHAR || it.type == KeyType.SPACE }
        assertTrue(queryKeys.isNotEmpty())
        assertTrue(queryKeys.all { it.popupLabels.isEmpty() && it.hint.isEmpty() })
    }

    @Test
    fun `standard symbols row3 uses safe weights and keeps angle brackets`() {
        val rows = KeyboardLayout.rowsFor(KeyboardLayout.Mode.SYMBOLS, KeyboardLayoutPreset.STANDARD)
        val row3 = rows[2]
        assertEquals(1.25f, row3.first { it.type == KeyType.MODE_123 }.weight, 0.0001f)
        assertEquals(1.25f, row3.first { it.type == KeyType.BACKSPACE }.weight, 0.0001f)
        assertEquals(9, row3.count { it.type == KeyType.CHAR })
        assertEquals(11.5, row3.sumOf { it.weight.toDouble() }, 0.001)

        val labels = rows.flatten().map { it.label }
        assertTrue("<" in labels)
        assertTrue(">" in labels)
        assertEquals(10.0, rows[3].sumOf { it.weight.toDouble() }, 0.001)
    }

    @Test
    fun `standard numbers rows sum cleanly`() {
        val rows = KeyboardLayout.rowsFor(KeyboardLayout.Mode.NUMBERS, KeyboardLayoutPreset.STANDARD)
        assertEquals(10.0, rows[0].sumOf { it.weight.toDouble() }, 0.001)
        assertEquals(10.0, rows[1].sumOf { it.weight.toDouble() }, 0.001)
        assertEquals(10.0, rows[2].sumOf { it.weight.toDouble() }, 0.001)
        assertEquals(10.0, rows[3].sumOf { it.weight.toDouble() }, 0.001)
    }

    @Test
    fun `effective metrics cap heights on landscape and short screens`() {
        assertEquals(
            KeyboardMetrics.STANDARD,
            KeyboardMetrics.effective(KeyboardLayoutPreset.STANDARD, isLandscape = false, screenHeightDp = 800),
        )
        val landscape = KeyboardMetrics.effective(
            KeyboardLayoutPreset.STANDARD,
            isLandscape = true,
            screenHeightDp = 360,
        )
        assertTrue(landscape.rowHeightDp <= 38)
        assertTrue(landscape.rowGapDp <= 4)
        assertTrue(landscape.toolbarHeightDp <= 36)
        assertTrue(landscape.searchPanelHeightDp <= 84)
        assertEquals(3 * landscape.rowHeightDp + 3 * landscape.rowGapDp, landscape.browsePanelHeightDp)
    }
}
