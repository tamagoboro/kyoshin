package com.tamagoboro.kyoshin.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tamagoboro.kyoshin.data.Scale
import com.tamagoboro.kyoshin.data.Settings

private val Dark = darkColorScheme(
    primary = Color(0xFF7CB7FF),
    onPrimary = Color(0xFF0B1A2E),
    secondary = Color(0xFFFFB86B),
    background = Color(0xFF11161F),
    surface = Color(0xFF161D29),
    surfaceVariant = Color(0xFF1F2836),
    onBackground = Color(0xFFE5E9F0),
    onSurface = Color(0xFFE5E9F0),
    onSurfaceVariant = Color(0xFFAAB4C3),
    error = Color(0xFFFF6B6B),
)

private val Light = lightColorScheme(
    primary = Color(0xFF1D5FBF),
    secondary = Color(0xFFB45309),
    background = Color(0xFFF6F7F9),
    surface = Color.White,
    surfaceVariant = Color(0xFFE9EDF2),
)

@Composable
fun KyoshinTheme(content: @Composable () -> Unit) {
    val v by Settings.version.collectAsState()
    val sys = isSystemInDarkTheme()
    val dark = when (Settings.theme.also { v.hashCode() }) {
        "light" -> false
        "system" -> sys
        else -> true
    }
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}

/** 震度を四角いバッジで表示 */
@Composable
fun ScaleBadge(code: Int, size: Dp = 40.dp, fontSize: Int = 16) {
    Box(
        Modifier.defaultMinSize(size, size).clip(RoundedCornerShape(8.dp)).background(Scale.color(code)).padding(horizontal = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(Scale.label(code), color = Scale.textColor(code), fontSize = fontSize.sp, fontWeight = FontWeight.Bold)
    }
}
