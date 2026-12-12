package com.example.muify.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Muify Color Tokens — Custom Mix (Deep Punchy Dark)
 * Top: #47122D | Bottom: #000000 | Accent: #FF2E93
 */
object MuifyColors {
    // 1. Core Bottom Canvas & Docked Chrome (Deep Punchy OLED Dark)
    val BaseCanvas = Color(0xFF000000)
    val BottomNavBar = Color(0xFF0B0810)
    val MiniPlayerSurface = Color(0xFF140F1A)
    val CardSurface = Color(0xFF120E18)
    val PlaceholderSurface = Color(0xFF1B1524)
    val HeroCardSurface = Color(0xFF1E1122)
    val UpNextSurface = Color(0xFF06040A)

    // 2. Top Color & Ambient Gradients (Reach: 72%, Intensity: 86%)
    val TopColor = Color(0xFF47122D)
    val TopWashGradientStops = listOf(
        Color(0xFF3A0E26),
        Color(0xFF210819),
        Color(0xFF0D040D),
        Color.Transparent
    )
    val ExpandedPlayerGradient = listOf(
        Color(0xFF3A0E26),
        Color(0xFF000000)
    )

    // 3. Accent & Foreground
    val Accent = Color(0xFFFF2E93)
    val OnAccent = Color(0xFF000000)
    val Foreground = Color(0xFFFFFFFF)
    val Muted = Color(0xFFCECECE)

    // Screen aliases wired across Muify composables
    val Background = BaseCanvas
    val Surface = CardSurface
    val FlatHeavyFill = MiniPlayerSurface
    val BottomNav = BottomNavBar
    val Placeholder = PlaceholderSurface
    val OverflowMenu = CardSurface
    val FlatChipFill = CardSurface.copy(alpha = 0.84f)
    val OutlinedHeaderButton = CardSurface.copy(alpha = 0.72f)
    val TransportCircle = CardSurface
    val FavouriteCircle = CardSurface
    val HeroCard = HeroCardSurface
    val ExpandedPlayerTop = ExpandedPlayerGradient.first()
    val ProfileStatTile = PlaceholderSurface
    val TopWashTop = TopWashGradientStops[0]
    val TopWashMid = TopWashGradientStops[1]
    val TopWashLow = TopWashGradientStops[2]
    val WelcomeRadialStart = TopColor
    val WelcomeRadialMid = TopWashGradientStops[1]
}
