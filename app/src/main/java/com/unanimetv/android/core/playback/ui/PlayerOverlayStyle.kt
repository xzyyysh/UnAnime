package com.unanimetv.android.core.playback.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object PlayerOverlayStyle {
    val circleBackground = Color.Black.copy(alpha = 0.35f)
    val circleBackgroundStrong = Color.Black.copy(alpha = 0.45f)
    val menuBackground = Color.Black.copy(alpha = 0.75f)
    val menuShape = RoundedCornerShape(8.dp)

    val settingsSize = 34.dp
    val settingsIconSize = 18.dp
    val settingsMenuOffset = 38.dp

    val playSize = 56.dp
    val playIconSize = 36.dp

    val skipSize = 38.dp
}
