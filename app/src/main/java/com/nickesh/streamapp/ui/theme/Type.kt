package com.nickesh.streamapp.ui.theme

import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.nickesh.streamapp.R

/**
 * The app's typeface: Outfit, a geometric sans, matching the TV Launcher app.
 * Copied in as font resources (project-isolation: no cross-repo references).
 */
val Outfit = FontFamily(
    Font(R.font.outfit_200, FontWeight.W200),
    Font(R.font.outfit_300, FontWeight.W300),
    Font(R.font.outfit_400, FontWeight.W400),
    Font(R.font.outfit_500, FontWeight.W500),
    Font(R.font.outfit_600, FontWeight.W600),
)

/** Monospace companion, for keys, IDs and fixed-width values. */
val RobotoMono = FontFamily(
    Font(R.font.roboto_mono_500, FontWeight.W500),
    Font(R.font.roboto_mono_600, FontWeight.W600),
)
