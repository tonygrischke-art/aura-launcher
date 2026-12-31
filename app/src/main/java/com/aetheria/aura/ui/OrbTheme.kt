package com.aetheria.aura.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * OrbTheme — the single shared theme for every Eve screen.
 *
 * Every value below is taken directly from the floating orb's source code
 * ([com.aetheria.aura.overlay.FloatingOrbService]) so the screens match the orb:
 *
 *   OrbView shell      Color.argb(26, 255, 255, 255)   ~10% white glass circle
 *   OrbView rim        1dp stroke Color.argb(128,255,255,255)  thin light border
 *   OrbView halo       #EAF8FF -> #D6ECFC -> transparent
 *   OrbView sweep      #FF4DC4 #F06292 #00E5FF #98FFCE #40E0D0 #5AD0FF #B388FF
 *   Command deck card  Color.argb(224, 11, 15, 20) = #0B0F14 @ 88%  (0xE00B0F14)
 *   Command deck rim   1dp Color.argb(128,255,255,255)
 *   Command deck cyan  #7CE8FF (title / Send), #0B0F14 on the Send fill
 *   Res/values/colors  #000000 background, #00E5FF cyan, #8B5CF6 violet
 */
object OrbTheme {
    // Base
    val Black = Color(0xFF000000)

    // Glass panels (deck card #0B0F14 at increasing opacity)
    val GlassPanelSoft = Color(0xCC0B0F14)      // 80% — ask / input bars
    val GlassPanel = Color(0xE00B0F14)          // 88% — exact deck card color
    val GlassPanelStrong = Color(0xF00B0F14)    // 94% — sheets, drawers
    val GlassPanelSolid = Color(0xFF0B0F14)     // opaque — full-height sheets
    val GlassBubbleEve = Color(0xFF14181F)      // Eve chat bubble
    val GlassBubbleUser = Color(0xFF123A44)     // user chat bubble (dark cyan)

    // Translucent white fills (orb shell / drawer rows / search fields)
    val GlassFillSofter = Color(0x0AFFFFFF)     // ~4%  — faint rows
    val GlassFillSoft = Color(0x14FFFFFF)       // ~8%  — search fields
    val GlassFill = Color(0x1AFFFFFF)           // ~10% — exact orb shell
    val GlassFillBright = Color(0x26FFFFFF)     // ~15%

    // Thin light borders (exact orb rim is 1dp 50% white)
    val GlassBorder = Color(0x80FFFFFF)         // exact orb rim / deck rim
    val GlassBorderSoft = Color(0x47FFFFFF)     // ~28% — handles, quiet rims
    val BorderSubtle = Color(0x1AFFFFFF)        // ~10% — icon tiles
    val BorderAccentSoft = Color(0x337CE8FF)    // cyan 20% — accent rims

    // Cyan accents (exact: deck #7CE8FF, orb sweep #00E5FF / #5AD0FF, res #00E5FF)
    val Cyan = Color(0xFF7CE8FF)
    val CyanDeep = Color(0xFF00E5FF)
    val CyanGlow = Color(0xFF5AD0FF)
    val CyanOnDark = Color(0xFF0B0F14)          // text on cyan fills

    // Violet accents (exact: orb sweep #B388FF, res #8B5CF6)
    val Violet = Color(0xFFB388FF)
    val VioletDeep = Color(0xFF8B5CF6)

    // The rest of the orb sweep, for gradients and glows
    val Magenta = Color(0xFFFF4DC4)
    val Pink = Color(0xFFF06292)
    val Mint = Color(0xFF98FFCE)
    val Aqua = Color(0xFF40E0D0)

    // Halo (exact orb halo stops)
    val HaloTop = Color(0xEAEAF8FF)
    val HaloMid = Color(0x40D6ECFC)

    // Status / semantic (kept from the old palette; not part of the orb)
    val Amber = Color(0xFFF59E0B)
    val AmberSoft = Color(0x26F59E0B)
    val AmberBorder = Color(0x66F59E0B)
    val AmberText = Color(0xFFFFD54F)

    // Text
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xB3FFFFFF)       // ~70%
    val TextDim = Color(0x66FFFFFF)             // ~40%
    val TextFaint = Color(0x4DFFFFFF)           // ~30%

    // Scrims behind sheets / drawers
    val Scrim = Color(0xCC000000)
    val ScrimSoft = Color(0x99000000)

    /** Soft cyan→violet glow used on hero surfaces (ask bar, sheets, tiles). */
    fun Modifier.orbGlow(shape: RoundedCornerShape, elevation: androidx.compose.ui.unit.Dp = 18.dp): Modifier =
        this.shadow(elevation, shape, ambientColor = VioletDeep, spotColor = CyanDeep)

    /** Translucent glass panel: faint white fill, 1dp thin light border, big radius. */
    fun Modifier.orbGlass(
        cornerRadius: androidx.compose.ui.unit.Dp = 16.dp,
        fill: Color = GlassFillSofter,
        border: Color = GlassBorderSoft,
        glow: Boolean = false
    ): Modifier {
        val shape = RoundedCornerShape(cornerRadius)
        var m = this
        if (glow) m = m.orbGlow(shape)
        return m.clip(shape).background(fill).border(1.dp, border, shape)
    }
}
