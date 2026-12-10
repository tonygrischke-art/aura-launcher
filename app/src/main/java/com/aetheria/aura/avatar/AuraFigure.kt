package com.aetheria.aura.avatar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp

@Composable
fun AuraFigure(mood: AuraMood, modifier: Modifier = Modifier) {
    // Note: Animated orb rendering is handled by OrbRenderer in AuraHomeScreen
    // aura_figure.jpg was deleted as part of Phase 2 defects fix
    val placeholder = SolidColor(Color.Transparent)
    Canvas(modifier = modifier.background(placeholder)) {
        // Orb rendering via OrbRenderer composable
    }
}