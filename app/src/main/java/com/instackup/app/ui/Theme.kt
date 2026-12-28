@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package com.instackup.app.ui

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.instackup.app.AppVm
import com.instackup.app.DarkMode
import com.instackup.app.Skin

val LocalIg = staticCompositionLocalOf { true }
val LocalDark = staticCompositionLocalOf { false }
val LocalVm = staticCompositionLocalOf<AppVm> { error("vm") }

val IgRed = Color(0xFFFF3040)
val IgBlue = Color(0xFF0095F6)
val StoryRing = Brush.linearGradient(listOf(Color(0xFFFEDA75), Color(0xFFFA7E1E), Color(0xFFD62976), Color(0xFF962FBF), Color(0xFF4F5BD5)))

private val igLight = lightColorScheme(
    primary = IgBlue, onPrimary = Color.White, primaryContainer = Color(0xFFE0F1FF), onPrimaryContainer = Color(0xFF00376B),
    secondary = Color(0xFF000000), onSecondary = Color.White, secondaryContainer = Color(0xFFEFEFEF), onSecondaryContainer = Color.Black,
    tertiary = IgRed, background = Color.White, onBackground = Color.Black, surface = Color.White, onSurface = Color.Black,
    surfaceVariant = Color(0xFFEFEFEF), onSurfaceVariant = Color(0xFF737373), outline = Color(0xFFDBDBDB), outlineVariant = Color(0xFFDBDBDB),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFF7F7F7),
    surfaceContainerHigh = Color(0xFFEFEFEF), surfaceContainerHighest = Color(0xFFE8E8E8), surfaceTint = Color.White,
)
private val igDark = darkColorScheme(
    primary = IgBlue, onPrimary = Color.White, primaryContainer = Color(0xFF00376B), onPrimaryContainer = Color(0xFFE0F1FF),
    secondary = Color.White, onSecondary = Color.Black, secondaryContainer = Color(0xFF262626), onSecondaryContainer = Color.White,
    tertiary = IgRed, background = Color.Black, onBackground = Color(0xFFF5F5F5), surface = Color.Black, onSurface = Color(0xFFF5F5F5),
    surfaceVariant = Color(0xFF262626), onSurfaceVariant = Color(0xFFA8A8A8), outline = Color(0xFF363636), outlineVariant = Color(0xFF262626),
    surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0C0C0C), surfaceContainer = Color(0xFF121212),
    surfaceContainerHigh = Color(0xFF262626), surfaceContainerHighest = Color(0xFF303030), surfaceTint = Color.Black,
)

private val exLight = lightColorScheme(
    primary = Color(0xFF8E2A6B), onPrimary = Color.White, primaryContainer = Color(0xFFFFD8EA), onPrimaryContainer = Color(0xFF3A0029),
    secondary = Color(0xFF6B4FA0), onSecondary = Color.White, secondaryContainer = Color(0xFFEBDCFF), onSecondaryContainer = Color(0xFF26005A),
    tertiary = Color(0xFFA23F0E), onTertiary = Color.White, tertiaryContainer = Color(0xFFFFDBCC), onTertiaryContainer = Color(0xFF370E00),
    background = Color(0xFFFFF8F9), onBackground = Color(0xFF21191D), surface = Color(0xFFFFF8F9), onSurface = Color(0xFF21191D),
    surfaceVariant = Color(0xFFF1DEE5), onSurfaceVariant = Color(0xFF524249), outline = Color(0xFF84727A), outlineVariant = Color(0xFFD5C2C9),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFEF0F5), surfaceContainer = Color(0xFFF9EAF0),
    surfaceContainerHigh = Color(0xFFF3E4EA), surfaceContainerHighest = Color(0xFFEDDFE4),
)
private val exDark = darkColorScheme(
    primary = Color(0xFFFFAFD6), onPrimary = Color(0xFF570540), primaryContainer = Color(0xFF722057), onPrimaryContainer = Color(0xFFFFD8EA),
    secondary = Color(0xFFD4BBFF), onSecondary = Color(0xFF3B1D6F), secondaryContainer = Color(0xFF523687), onSecondaryContainer = Color(0xFFEBDCFF),
    tertiary = Color(0xFFFFB695), onTertiary = Color(0xFF571E00), tertiaryContainer = Color(0xFF7B2F04), onTertiaryContainer = Color(0xFFFFDBCC),
    background = Color(0xFF181115), onBackground = Color(0xFFEDDFE4), surface = Color(0xFF181115), onSurface = Color(0xFFEDDFE4),
    surfaceVariant = Color(0xFF524249), onSurfaceVariant = Color(0xFFD5C2C9), outline = Color(0xFF9D8C93), outlineVariant = Color(0xFF524249),
    surfaceContainerLowest = Color(0xFF130C10), surfaceContainerLow = Color(0xFF21191D), surfaceContainer = Color(0xFF251D21),
    surfaceContainerHigh = Color(0xFF30282C), surfaceContainerHighest = Color(0xFF3B3237),
)

private val igType = Typography().let { t ->
    t.copy(
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold, fontSize = 20.sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        bodyLarge = t.bodyLarge.copy(fontSize = 15.sp, lineHeight = 20.sp, letterSpacing = 0.sp),
        bodyMedium = t.bodyMedium.copy(letterSpacing = 0.sp, lineHeight = 18.sp),
        bodySmall = t.bodySmall.copy(letterSpacing = 0.sp),
    )
}

@Composable
fun InstackupTheme(vm: AppVm, content: @Composable () -> Unit) {
    val dark = when (vm.dark) { DarkMode.SYSTEM -> isSystemInDarkTheme(); DarkMode.LIGHT -> false; DarkMode.DARK -> true }
    val ig = vm.skin == Skin.INSTAGRAM
    val ctx = LocalContext.current
    val view = LocalView.current
    SideEffect {
        (view.context as? Activity)?.window?.let { w ->
            WindowCompat.getInsetsController(w, view).run { isAppearanceLightStatusBars = !dark; isAppearanceLightNavigationBars = !dark }
        }
    }
    CompositionLocalProvider(LocalIg provides ig, LocalDark provides dark, LocalVm provides vm) {
        if (ig) MaterialTheme(if (dark) igDark else igLight, typography = igType, content = content)
        else MaterialExpressiveTheme(
            colorScheme = when {
                vm.dynamicColor && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
                dark -> exDark
                else -> exLight
            },
            motionScheme = MotionScheme.expressive(),
            content = content,
        )
    }
}
