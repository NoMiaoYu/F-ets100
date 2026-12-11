package com.fastets.desktop

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.rememberDynamicColorScheme
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeColorSpec
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.ThemePaletteStyle

enum class Skin { Miuix, Material }

val LocalSkin = staticCompositionLocalOf { Skin.Miuix }
val LocalDarkTheme = staticCompositionLocalOf { false }

@Composable
fun FastetsTheme(
    skin: Skin,
    dark: Boolean,
    keyColor: Int,
    content: @Composable () -> Unit
) {
    CompositionLocalProvider(
        LocalSkin provides skin,
        LocalDarkTheme provides dark
    ) {
        if (skin == Skin.Miuix) {
            val controller = ThemeController(
                if (dark) ColorSchemeMode.Dark else ColorSchemeMode.Light,
                keyColor = Color(keyColor),
                isDark = dark,
                paletteStyle = ThemePaletteStyle.TonalSpot,
                colorSpec = ThemeColorSpec.Spec2025
            )
            MiuixTheme(controller = controller, content = content)
        } else {
            val scheme = rememberDynamicColorScheme(
                seedColor = Color(keyColor),
                isDark = dark,
                isAmoled = false,
                style = PaletteStyle.TonalSpot,
                specVersion = ColorSpec.SpecVersion.SPEC_2025
            )
            MaterialTheme(colorScheme = scheme, content = content)
        }
    }
}
