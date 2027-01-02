package me.trion.whispertype.ime

enum class KeyType {
    CHAR,
    SHIFT,
    BACKSPACE,
    SPACE,
    ENTER,
    MODE_ABC,
    MODE_123,
    MODE_SYMBOLS,
    MODE_EMOJI,
    MIC,
    COMMA,
    PERIOD
}

enum class KeyboardLayoutPreset(val key: String) {
    CLASSIC("classic"),
    STANDARD("standard"),
}

data class KeyboardMetrics(
    val rowHeightDp: Int,
    val rowGapDp: Int,
    val keyGapDp: Float,
    val toolbarHeightDp: Int,
    val letterRadiusDp: Float,
    val pillModKeys: Boolean,
    val row2SideInsetFraction: Float,
    val emojiSearchLeftInsetFraction: Float,
    val searchPanelHeightDp: Int,
    val browsePanelHeightDp: Int,
) {
    companion object {
        val CLASSIC = KeyboardMetrics(
            rowHeightDp = 48,
            rowGapDp = 6,
            keyGapDp = 1.5f,
            toolbarHeightDp = 36,
            letterRadiusDp = 8f,
            pillModKeys = false,
            row2SideInsetFraction = 0f,
            emojiSearchLeftInsetFraction = 0f,
            searchPanelHeightDp = 112,
            browsePanelHeightDp = 162,
        )

        val STANDARD = KeyboardMetrics(
            rowHeightDp = 50,
            rowGapDp = 8,
            keyGapDp = 2.0f,
            toolbarHeightDp = 44,
            letterRadiusDp = 6f,
            pillModKeys = true,
            row2SideInsetFraction = 0.05f,
            emojiSearchLeftInsetFraction = 0.15f,
            searchPanelHeightDp = 112,
            browsePanelHeightDp = 174,
        )

        fun forPreset(preset: KeyboardLayoutPreset): KeyboardMetrics = when (preset) {
            KeyboardLayoutPreset.CLASSIC -> CLASSIC
            KeyboardLayoutPreset.STANDARD -> STANDARD
        }

        fun effective(
            preset: KeyboardLayoutPreset,
            isLandscape: Boolean,
            screenHeightDp: Int,
        ): KeyboardMetrics {
            val base = forPreset(preset)
            if (!isLandscape && screenHeightDp >= 480) return base
            val rowHeightDp = minOf(base.rowHeightDp, 38)
            val rowGapDp = minOf(base.rowGapDp, 4)
            val toolbarHeightDp = minOf(base.toolbarHeightDp, 36)
            val searchPanelHeightDp = minOf(base.searchPanelHeightDp, 84)
            val browsePanelHeightDp = 3 * rowHeightDp + 3 * rowGapDp
            return base.copy(
                rowHeightDp = rowHeightDp,
                rowGapDp = rowGapDp,
                toolbarHeightDp = toolbarHeightDp,
                searchPanelHeightDp = searchPanelHeightDp,
                browsePanelHeightDp = browsePanelHeightDp,
            )
        }
    }
}

data class KeyDef(
    val type: KeyType,
    val label: String = "",
    val shiftLabel: String = "",
    val code: Int = 0,
    val weight: Float = 1f,
    val icon: Boolean = false,
    val popupLabels: List<String> = emptyList(),
    val hint: String = "",
)

object KeyboardLayout {
    enum class Mode { LETTERS, NUMBERS, SYMBOLS, EMOJI }

    private fun letter(c: String): KeyDef {
        return KeyDef(
            KeyType.CHAR,
            c,
            c.uppercase(),
            c[0].code,
            popupLabels = KeyPopupCatalog.popupsFor(c)
        )
    }

    private fun standardLetter(c: String, hint: String = ""): KeyDef = KeyDef(
        type = KeyType.CHAR,
        label = c,
        shiftLabel = c.uppercase(),
        code = c[0].code,
        popupLabels = KeyPopupCatalog.popupsFor(c),
        hint = hint,
    )

    private fun searchLetter(c: String): KeyDef = KeyDef(
        type = KeyType.CHAR,
        label = c,
        shiftLabel = c.uppercase(),
        code = c[0].code,
        popupLabels = emptyList(),
    )

    private fun symbol(c: String): KeyDef {
        return KeyDef(
            KeyType.CHAR,
            c,
            c,
            if (c.length == 1) c[0].code else 0,
            popupLabels = KeyPopupCatalog.popupsFor(c)
        )
    }

    private val bottomLetters = listOf(
        KeyDef(KeyType.MODE_123, "?123", weight = 1.4f),
        KeyDef(KeyType.MODE_EMOJI, "😀", weight = 1.2f),
        KeyDef(KeyType.COMMA, ",", ",", popupLabels = KeyPopupCatalog.popupsFor(",")),
        KeyDef(KeyType.MIC, "mic", weight = 1.2f, icon = true),
        KeyDef(KeyType.SPACE, "space", weight = 3.0f, popupLabels = KeyPopupCatalog.popupsFor(" ")),
        KeyDef(KeyType.PERIOD, ".", ".", popupLabels = KeyPopupCatalog.popupsFor(".")),
        KeyDef(KeyType.ENTER, "⏎", weight = 1.6f)
    )

    private val bottomOther = listOf(
        KeyDef(KeyType.MODE_ABC, "ABC", weight = 1.4f),
        KeyDef(KeyType.COMMA, ",", ",", popupLabels = KeyPopupCatalog.popupsFor(",")),
        KeyDef(KeyType.MIC, "mic", weight = 1.2f, icon = true),
        KeyDef(KeyType.SPACE, "space", weight = 4.2f, popupLabels = KeyPopupCatalog.popupsFor(" ")),
        KeyDef(KeyType.PERIOD, ".", ".", popupLabels = KeyPopupCatalog.popupsFor(".")),
        KeyDef(KeyType.ENTER, "⏎", weight = 1.6f)
    )

    private val emojiSearchThird = listOf(
        *listOf("z", "x", "c", "v", "b", "n", "m").map(::searchLetter).toTypedArray(),
        KeyDef(KeyType.BACKSPACE, "⌫", weight = 1.4f, icon = true),
    )

    private val bottomEmojiSearch = listOf(
        KeyDef(KeyType.MODE_ABC, "ABC", weight = 1.4f),
        KeyDef(KeyType.MODE_EMOJI, "😀", weight = 1.2f),
        KeyDef(KeyType.SPACE, "space", weight = 5.0f, popupLabels = emptyList()),
    )

    val letters: List<List<KeyDef>> = listOf(
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p").map { letter(it) },
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l").map { letter(it) },
        listOf(
            KeyDef(KeyType.SHIFT, "⇧", weight = 1.4f, icon = true),
            *listOf("z", "x", "c", "v", "b", "n", "m").map { letter(it) }.toTypedArray(),
            KeyDef(KeyType.BACKSPACE, "⌫", weight = 1.4f, icon = true)
        ),
        bottomLetters
    )

    val emojiSearch: List<List<KeyDef>> = listOf(
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p").map(::searchLetter),
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l").map(::searchLetter),
        emojiSearchThird,
        bottomEmojiSearch,
    )

    val numbers: List<List<KeyDef>> = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").map { symbol(it) },
        listOf(
            symbol("@"),
            symbol("#"),
            symbol("$"),
            symbol("%"),
            symbol("&"),
            symbol("-"),
            symbol("+"),
            symbol("("),
            symbol(")"),
            symbol("/")
        ),
        listOf(
            KeyDef(KeyType.MODE_SYMBOLS, "=\\<", weight = 1.4f),
            *listOf("*", "\"", "'", ":", ";").map { symbol(it) }.toTypedArray(),
            symbol("!"),
            symbol("?"),
            KeyDef(KeyType.BACKSPACE, "⌫", weight = 1.4f, icon = true)
        ),
        bottomOther
    )

    val symbols: List<List<KeyDef>> = listOf(
        listOf("~", "`", "|", "•", "√", "π", "÷", "×", "¶", "∆").map { symbol(it) },
        listOf("£", "€", "¥", "^", "°", "=", "{", "}", "\\").map { symbol(it) },
        listOf(
            KeyDef(KeyType.MODE_123, "?123", weight = 1.4f),
            *listOf("%", "©", "®", "™", "✓", "<", ">", "[", "]").map { symbol(it) }.toTypedArray(),
            KeyDef(KeyType.BACKSPACE, "⌫", weight = 1.4f, icon = true)
        ),
        bottomOther
    )

    val emoji: List<List<KeyDef>> = listOf(
        emptyList(),
        emptyList(),
        emptyList(),
        bottomOther
    )

    private val bottomLettersStandard = listOf(
        KeyDef(KeyType.MODE_123, "?123", weight = 1.5f),
        KeyDef(KeyType.COMMA, ",", ",", popupLabels = KeyPopupCatalog.popupsFor(",")),
        KeyDef(KeyType.SPACE, "space", weight = 5.0f, popupLabels = KeyPopupCatalog.popupsFor(" ")),
        KeyDef(KeyType.PERIOD, ".", ".", popupLabels = KeyPopupCatalog.popupsFor(".")),
        KeyDef(KeyType.ENTER, "⏎", weight = 1.5f),
    )

    private val bottomOtherStandard = listOf(
        KeyDef(KeyType.MODE_ABC, "ABC", weight = 1.5f),
        KeyDef(KeyType.COMMA, ",", ",", popupLabels = KeyPopupCatalog.popupsFor(",")),
        KeyDef(KeyType.SPACE, "space", weight = 5.0f, popupLabels = KeyPopupCatalog.popupsFor(" ")),
        KeyDef(KeyType.PERIOD, ".", ".", popupLabels = KeyPopupCatalog.popupsFor(".")),
        KeyDef(KeyType.ENTER, "⏎", weight = 1.5f),
    )

    private val emojiSearchThirdStandard = listOf(
        *listOf("z", "x", "c", "v", "b", "n", "m").map(::searchLetter).toTypedArray(),
        KeyDef(KeyType.BACKSPACE, "⌫", weight = 1.5f, icon = true),
    )

    private val bottomEmojiSearchStandard = listOf(
        KeyDef(KeyType.MODE_ABC, "ABC", weight = 1.5f),
        KeyDef(KeyType.MODE_EMOJI, "😀", weight = 1.5f),
        KeyDef(KeyType.SPACE, "space", weight = 7.0f, popupLabels = emptyList()),
    )

    private val lettersStandard: List<List<KeyDef>> = listOf(
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p").map {
            standardLetter(it, hint = KeyPopupCatalog.digitHintFor(it).orEmpty())
        },
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l").map { standardLetter(it) },
        listOf(
            KeyDef(KeyType.SHIFT, "⇧", weight = 1.5f, icon = true),
            *listOf("z", "x", "c", "v", "b", "n", "m").map { standardLetter(it) }.toTypedArray(),
            KeyDef(KeyType.BACKSPACE, "⌫", weight = 1.5f, icon = true),
        ),
        bottomLettersStandard,
    )

    private val emojiSearchStandard: List<List<KeyDef>> = listOf(
        listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p").map(::searchLetter),
        listOf("a", "s", "d", "f", "g", "h", "j", "k", "l").map(::searchLetter),
        emojiSearchThirdStandard,
        bottomEmojiSearchStandard,
    )

    private val numbersStandard: List<List<KeyDef>> = listOf(
        listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0").map { symbol(it) },
        listOf("@", "#", "$", "%", "&", "-", "+", "(", ")", "/").map { symbol(it) },
        listOf(
            KeyDef(KeyType.MODE_SYMBOLS, "=\\<", weight = 1.5f),
            *listOf("*", "\"", "'", ":", ";", "!", "?").map { symbol(it) }.toTypedArray(),
            KeyDef(KeyType.BACKSPACE, "⌫", weight = 1.5f, icon = true),
        ),
        bottomOtherStandard,
    )

    private val symbolsStandard: List<List<KeyDef>> = listOf(
        listOf("~", "`", "|", "•", "√", "π", "÷", "×", "¶", "∆").map { symbol(it) },
        listOf("£", "€", "¥", "^", "°", "=", "{", "}", "\\").map { symbol(it) },
        listOf(
            KeyDef(KeyType.MODE_123, "?123", weight = 1.25f),
            *listOf("%", "©", "®", "™", "✓", "<", ">", "[", "]").map { symbol(it) }.toTypedArray(),
            KeyDef(KeyType.BACKSPACE, "⌫", weight = 1.25f, icon = true),
        ),
        bottomOtherStandard,
    )

    private val emojiStandard: List<List<KeyDef>> = listOf(
        emptyList(),
        emptyList(),
        emptyList(),
        bottomOtherStandard,
    )

    fun rowsFor(mode: Mode): List<List<KeyDef>> = when (mode) {
        Mode.LETTERS -> letters
        Mode.NUMBERS -> numbers
        Mode.SYMBOLS -> symbols
        Mode.EMOJI -> emoji
    }

    fun rowsFor(mode: Mode, preset: KeyboardLayoutPreset): List<List<KeyDef>> = when (preset) {
        KeyboardLayoutPreset.CLASSIC -> rowsFor(mode)
        KeyboardLayoutPreset.STANDARD -> when (mode) {
            Mode.LETTERS -> lettersStandard
            Mode.NUMBERS -> numbersStandard
            Mode.SYMBOLS -> symbolsStandard
            Mode.EMOJI -> emojiStandard
        }
    }

    fun emojiSearchRows(preset: KeyboardLayoutPreset): List<List<KeyDef>> = when (preset) {
        KeyboardLayoutPreset.CLASSIC -> emojiSearch
        KeyboardLayoutPreset.STANDARD -> emojiSearchStandard
    }
}
