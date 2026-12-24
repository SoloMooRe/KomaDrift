package com.mangaflow.app.ui.theme

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class SystemBarSafeInsets(
    val top: Dp = 0.dp,
    val bottom: Dp = 0.dp
)

val LocalSystemBarSafeInsets = compositionLocalOf { SystemBarSafeInsets() }
