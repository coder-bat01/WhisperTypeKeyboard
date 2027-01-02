package me.trion.whispertype.ime

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.annotation.ColorRes
import androidx.annotation.RequiresApi

object KeyboardPaletteResolver {
    fun isNightMode(context: Context): Boolean {
        val nightFlags = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return nightFlags == Configuration.UI_MODE_NIGHT_YES
    }

    fun resolve(context: Context, mode: KeyboardThemeMode): KeyboardPalette {
        val night = isNightMode(context)
        return when (KeyboardPalette.resolveMode(mode, night, Build.VERSION.SDK_INT)) {
            KeyboardThemeMode.DARK -> KeyboardPalette.DARK
            KeyboardThemeMode.LIGHT -> KeyboardPalette.LIGHT
            KeyboardThemeMode.DYNAMIC -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    resolveDynamic(context, night)
                } else {
                    if (night) KeyboardPalette.DARK else KeyboardPalette.LIGHT
                }
            }
            KeyboardThemeMode.SYSTEM -> if (night) KeyboardPalette.DARK else KeyboardPalette.LIGHT
        }
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun resolveDynamic(context: Context, isNight: Boolean): KeyboardPalette {
        fun color(@ColorRes id: Int): Int = context.getColor(id)
        val semantic = if (isNight) KeyboardPalette.DARK else KeyboardPalette.LIGHT
        if (isNight) {
            val keyboardBg = color(android.R.color.system_neutral1_900)
            val keyBg = color(android.R.color.system_neutral1_800)
            val keySpecialBg = color(android.R.color.system_neutral2_800)
            val actionBg = color(android.R.color.system_accent1_200)
            val onKey = KeyboardPalette.pickContrastingText(keyBg)
            return KeyboardPalette(
                keyboardBg = keyboardBg,
                statusBarBg = keyboardBg,
                keyBg = keyBg,
                keyBgPressed = color(android.R.color.system_neutral1_700),
                keySpecialBg = keySpecialBg,
                keySpecialBgPressed = color(android.R.color.system_neutral2_700),
                actionBg = actionBg,
                actionBgPressed = color(android.R.color.system_accent1_300),
                micBg = semantic.micBg,
                micBgPressed = semantic.micBgPressed,
                micActiveBg = semantic.micActiveBg,
                onKey = onKey,
                onKeySecondary = color(android.R.color.system_neutral2_200),
                onSpecial = KeyboardPalette.pickContrastingText(keySpecialBg),
                onAction = KeyboardPalette.pickContrastingText(actionBg),
                onMic = semantic.onMic,
                onMicActive = semantic.onMicActive,
                hintText = color(android.R.color.system_neutral2_200),
                statusWarn = semantic.statusWarn,
                divider = color(android.R.color.system_neutral2_700),
                ripple = 0x33FFFFFF,
                selectionHighlight = actionBg,
                popupBg = keyBg,
                popupSelectedBg = actionBg,
                swipeTrail = withAlpha(onKey, 0x96),
                isLightNavBar = false,
            )
        } else {
            val keyboardBg = color(android.R.color.system_neutral2_100)
            val keyBg = color(android.R.color.system_neutral1_10)
            val keySpecialBg = color(android.R.color.system_neutral2_200)
            val actionBg = color(android.R.color.system_accent1_600)
            val onKey = KeyboardPalette.pickContrastingText(keyBg)
            return KeyboardPalette(
                keyboardBg = keyboardBg,
                statusBarBg = keyboardBg,
                keyBg = keyBg,
                keyBgPressed = color(android.R.color.system_neutral2_200),
                keySpecialBg = keySpecialBg,
                keySpecialBgPressed = color(android.R.color.system_neutral2_300),
                actionBg = actionBg,
                actionBgPressed = color(android.R.color.system_accent1_700),
                micBg = semantic.micBg,
                micBgPressed = semantic.micBgPressed,
                micActiveBg = semantic.micActiveBg,
                onKey = onKey,
                onKeySecondary = color(android.R.color.system_neutral2_700),
                onSpecial = KeyboardPalette.pickContrastingText(keySpecialBg),
                onAction = KeyboardPalette.pickContrastingText(actionBg),
                onMic = semantic.onMic,
                onMicActive = semantic.onMicActive,
                hintText = color(android.R.color.system_neutral2_700),
                statusWarn = semantic.statusWarn,
                divider = color(android.R.color.system_neutral2_300),
                ripple = 0x26000000,
                selectionHighlight = actionBg,
                popupBg = keyBg,
                popupSelectedBg = actionBg,
                swipeTrail = withAlpha(onKey, 0x96),
                isLightNavBar = true,
            )
        }
    }

    private fun withAlpha(argb: Int, alpha: Int): Int =
        (argb and 0x00FFFFFF) or ((alpha and 0xFF) shl 24)
}
