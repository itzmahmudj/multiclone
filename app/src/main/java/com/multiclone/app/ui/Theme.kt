package com.multiclone.app.ui

import android.app.Activity
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

val Ink @Composable get() = MaterialTheme.colorScheme.background
val Slate @Composable get() = MaterialTheme.colorScheme.surface
val Glass @Composable get() = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = .94f)
val Edge @Composable get() = MaterialTheme.colorScheme.outlineVariant
val Frost @Composable get() = MaterialTheme.colorScheme.onSurface
val Muted @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val Cyan @Composable get() = MaterialTheme.colorScheme.primary
val Violet @Composable get() = MaterialTheme.colorScheme.tertiary
val Lilac @Composable get() = MaterialTheme.colorScheme.secondary
val Amber @Composable get() = if (Ink.luminance() < .4f) Color(0xffffc442) else Color(0xff734100)
val Verified @Composable get() = if (Ink.luminance() < .4f) Color(0xff61e6a3) else Color(0xff075c3c)
val Coral @Composable get() = MaterialTheme.colorScheme.error

@Composable
private fun motion(color: Color) = animateColorAsState(color, MotionPhysics.colors(), label = "palette").value

@Composable
fun MultiTheme(prefs: Prefs = Prefs(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = when (prefs.mode) {
        Mode.Dark -> true
        Mode.Light -> false
        Mode.System -> isSystemInDarkTheme()
    }
    val target = when {
        prefs.dynamic && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context)
            else dynamicLightColorScheme(context)
        dark -> darkColorScheme(
            primary = Color(0xff00e5ff), secondary = Color(0xffc2a8ff), tertiary = Color(0xff8a2be2),
            background = Color(0xff1c1f26), surface = Color(0xff1e222b), surfaceContainerHigh = Color(0xff21252e),
            onPrimary = Color(0xff061d23), onSurface = Color(0xfff3f5fc), onSurfaceVariant = Color(0xffb6c0d3),
            error = Color(0xffff939a), outlineVariant = Color(0x26ffffff))
        else -> lightColorScheme(
            primary = Color(0xff005363), secondary = Color(0xff54329e), tertiary = Color(0xff9358ed),
            background = Color(0xffe4e8f0), surface = Color(0xffe4e8f0), surfaceContainerHigh = Color(0xffe7ebf3),
            onPrimary = Color.White, onSurface = Color(0xff131826), onSurfaceVariant = Color(0xff515c71),
            error = Color(0xffad2241), outlineVariant = Color(0x23212e47))
    }
    val colors = target.copy(
        primary = motion(target.primary), secondary = motion(target.secondary), tertiary = motion(target.tertiary),
        background = motion(target.background), surface = motion(target.surface),
        surfaceContainerHigh = motion(target.surfaceContainerHigh), onPrimary = motion(target.onPrimary),
        onSurface = motion(target.onSurface), onSurfaceVariant = motion(target.onSurfaceVariant),
        error = motion(target.error), outlineVariant = motion(target.outlineVariant))
    val view = LocalView.current
    if (!view.isInEditMode && context is Activity) SideEffect {
        val insets = WindowCompat.getInsetsController(context.window, view)
        insets.isAppearanceLightStatusBars = !dark
        insets.isAppearanceLightNavigationBars = !dark
    }
    MaterialTheme(colorScheme = colors) {
        CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
            ProvideTextStyle(TextStyle(fontFamily = Sans, color = colors.onSurface, fontSize = 14.sp), content)
        }
    }
}
