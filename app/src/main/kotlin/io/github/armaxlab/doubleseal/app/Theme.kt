package io.github.armaxlab.doubleseal.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import io.github.armaxlab.doubleseal.wallet.Seal

private val Gold = Color(0xFFF2C14E)
private val Mint = Color(0xFF5CC8A7)

/** Each signature has one color in the whole app. */
val Seal.color: Color
    get() = when (this) {
        Seal.ED25519 -> Gold
        Seal.ML_DSA -> Mint
    }

private val colors = darkColorScheme(
    primary = Mint,
    onPrimary = Color(0xFF06231A),
    secondary = Gold,
    background = Color(0xFF0E1412),
    onBackground = Color(0xFFE6EDEA),
    surface = Color(0xFF0E1412),
    onSurface = Color(0xFFE6EDEA),
    surfaceContainer = Color(0xFF18211E),
    onSurfaceVariant = Color(0xFFA3B1AB),
    outline = Color(0xFF3B4944),
    error = Color(0xFFFF8A7A),
)

@Composable
fun DoubleSealTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, content = content)
}
