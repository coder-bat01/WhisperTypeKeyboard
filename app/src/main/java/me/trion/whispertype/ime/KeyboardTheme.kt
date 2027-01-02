package me.trion.whispertype.ime

import kotlin.math.pow

enum class KeyboardThemeMode(val key: String) {
    DARK("dark"),
    LIGHT("light"),
    SYSTEM("system"),
    DYNAMIC("dynamic"),
}

data class KeyboardPalette(
    val keyboardBg: Int,
    val statusBarBg: Int,
    val keyBg: Int,
    val keyBgPressed: Int,
    val keySpecialBg: Int,
    val keySpecialBgPressed: Int,
    val actionBg: Int,
    val actionBgPressed: Int,
    val micBg: Int,
    val micBgPressed: Int,
    val micActiveBg: Int,
    val onKey: Int,
    val onKeySecondary: Int,
    val onSpecial: Int,
    val onAction: Int,
    val onMic: Int,
    val onMicActive: Int,
    val hintText: Int,
    val statusWarn: Int,
    val divider: Int,
    val ripple: Int,
    val selectionHighlight: Int,
    val popupBg: Int,
    val popupSelectedBg: Int,
    val swipeTrail: Int,
    val isLightNavBar: Boolean,
) {
    companion object {
        val DARK = KeyboardPalette(
            keyboardBg = 0xFF1C1C1E.toInt(),
            statusBarBg = 0xFF2C2C2E.toInt(),
            keyBg = 0xFF3A3A3C.toInt(),
            keyBgPressed = 0xFF5A5A5C.toInt(),
            keySpecialBg = 0xFF2C2C2E.toInt(),
            keySpecialBgPressed = 0xFF48484A.toInt(),
            actionBg = 0xFF0A84FF.toInt(),
            actionBgPressed = 0xFF409CFF.toInt(),
            micBg = 0xFF30D158.toInt(),
            micBgPressed = 0xFF28B84C.toInt(),
            micActiveBg = 0xFFFF453A.toInt(),
            onKey = 0xFFFFFFFF.toInt(),
            onKeySecondary = 0xFFC7C7CC.toInt(),
            onSpecial = 0xFFFFFFFF.toInt(),
            onAction = 0xFF061626.toInt(),
            onMic = 0xFF06200D.toInt(),
            onMicActive = 0xFF2A0402.toInt(),
            hintText = 0xFFC7C7CC.toInt(),
            statusWarn = 0xFFFFD60A.toInt(),
            divider = 0xFF3A3A3C.toInt(),
            ripple = 0x33FFFFFF,
            selectionHighlight = 0xFF0A84FF.toInt(),
            popupBg = 0xFF242426.toInt(),
            popupSelectedBg = 0xFF0A84FF.toInt(),
            swipeTrail = 0x96FFFFFF.toInt(),
            isLightNavBar = false,
        )

        val LIGHT = KeyboardPalette(
            keyboardBg = 0xFFE9EEF5.toInt(),
            statusBarBg = 0xFFE9EEF5.toInt(),
            keyBg = 0xFFFFFFFF.toInt(),
            keyBgPressed = 0xFFD8E0EB.toInt(),
            keySpecialBg = 0xFFD2DBE7.toInt(),
            keySpecialBgPressed = 0xFFBCC8D8.toInt(),
            actionBg = 0xFF0B57D0.toInt(),
            actionBgPressed = 0xFF0842A0.toInt(),
            micBg = 0xFF146C2E.toInt(),
            micBgPressed = 0xFF0F5223.toInt(),
            micActiveBg = 0xFFB3261E.toInt(),
            onKey = 0xFF1A1C1E.toInt(),
            onKeySecondary = 0xFF444746.toInt(),
            onSpecial = 0xFF1A1C1E.toInt(),
            onAction = 0xFFFFFFFF.toInt(),
            onMic = 0xFFFFFFFF.toInt(),
            onMicActive = 0xFFFFFFFF.toInt(),
            hintText = 0xFF444746.toInt(),
            statusWarn = 0xFF8A4B00.toInt(),
            divider = 0xFFC4CCD6.toInt(),
            ripple = 0x26000000,
            selectionHighlight = 0xFF0B57D0.toInt(),
            popupBg = 0xFFF7F9FC.toInt(),
            popupSelectedBg = 0xFF0B57D0.toInt(),
            swipeTrail = 0x961A1C1E.toInt(),
            isLightNavBar = true,
        )

        fun resolveMode(
            mode: KeyboardThemeMode,
            isNightMode: Boolean,
            sdkInt: Int,
        ): KeyboardThemeMode = when (mode) {
            KeyboardThemeMode.DARK -> KeyboardThemeMode.DARK
            KeyboardThemeMode.LIGHT -> KeyboardThemeMode.LIGHT
            KeyboardThemeMode.SYSTEM -> {
                if (isNightMode) KeyboardThemeMode.DARK else KeyboardThemeMode.LIGHT
            }
            KeyboardThemeMode.DYNAMIC -> {
                if (sdkInt < 31) {
                    if (isNightMode) KeyboardThemeMode.DARK else KeyboardThemeMode.LIGHT
                } else {
                    KeyboardThemeMode.DYNAMIC
                }
            }
        }

        fun contrastRatio(fgArgb: Int, bgArgb: Int): Double {
            val l1 = relativeLuminance(fgArgb)
            val l2 = relativeLuminance(bgArgb)
            val lighter = maxOf(l1, l2)
            val darker = minOf(l1, l2)
            return (lighter + 0.05) / (darker + 0.05)
        }

        fun pickContrastingText(
            bgArgb: Int,
            dark: Int = 0xFF1A1C1E.toInt(),
            light: Int = 0xFFFFFFFF.toInt(),
        ): Int = if (contrastRatio(dark, bgArgb) >= contrastRatio(light, bgArgb)) dark else light

        private fun relativeLuminance(argb: Int): Double {
            val r = channelLuminance(argb ushr 16)
            val g = channelLuminance(argb ushr 8)
            val b = channelLuminance(argb)
            return 0.2126 * r + 0.7152 * g + 0.0722 * b
        }

        private fun channelLuminance(channel: Int): Double {
            val s = (channel and 0xFF) / 255.0
            return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
        }
    }
}
