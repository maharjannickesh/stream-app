package com.nickesh.streamapp.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nickesh.streamapp.data.CastMember
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.TitleDetails
import com.nickesh.streamapp.ui.Artwork
import com.nickesh.streamapp.ui.NO_DESCRIPTION
import com.nickesh.streamapp.ui.theme.Tokens

private const val CAST_SHOWN = 5
// The panel runs to the screen edges, so its text keeps to the TV safe area.
private val PanelPadding = Tokens.SafeH

/**
 * Read-only preview of [title], so nothing here takes focus. [details] arrives after the panel is
 * already up and fills in the cast and season count.
 */
@Composable
fun PreviewPanel(title: PlayableTitle, details: TitleDetails?, modifier: Modifier = Modifier) {
    val summary = title.summary
    Box(modifier) {
        // Faux glass needs something behind it: the backdrop shows faintly through the tint.
        Artwork(summary.backdropUrl, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Tokens.GlassFillStrong))
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(
                    0f to Tokens.Background.copy(alpha = 0.75f),
                    0.55f to Tokens.Background.copy(alpha = 0.5f),
                    1f to Color.Transparent,
                ),
            ),
        )
        // Melts the top into the screen behind, so there is no edge to read as a card.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Tokens.Background, 0.35f to Color.Transparent),
            ),
        )
        Column(
            Modifier.fillMaxSize().padding(start = PanelPadding, end = PanelPadding, top = 32.dp, bottom = Tokens.SafeV),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                summary.title,
                color = Tokens.Text,
                fontSize = 48.sp,
                lineHeight = 56.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                factsLine(
                    summary,
                    title.sources.firstNotNullOfOrNull { it.quality },
                    title.sources.firstNotNullOfOrNull { it.language },
                    details?.seasonCount?.takeIf { it > 0 }?.let { if (it == 1) "1 season" else "$it seasons" },
                ),
                color = Tokens.TextSecondary,
                fontSize = 24.sp,
            )
            Text(
                summary.overview ?: NO_DESCRIPTION,
                Modifier.width(1100.dp),
                color = Tokens.Text,
                fontSize = 24.sp,
                lineHeight = 34.sp,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            val cast = details?.cast.orEmpty().take(CAST_SHOWN)
            if (cast.isNotEmpty()) Cast(cast)
        }
        Text(
            "Press OK for more",
            Modifier.align(Alignment.BottomEnd).padding(end = PanelPadding, bottom = Tokens.SafeV),
            color = Tokens.Accent,
            fontSize = 24.sp,
        )
    }
}

@Composable
private fun Cast(cast: List<CastMember>) {
    Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Text(
            "Cast",
            Modifier.padding(top = 32.dp, end = 12.dp),
            color = Tokens.TextSecondary,
            fontSize = 24.sp,
        )
        cast.forEach { member ->
            Column(Modifier.width(170.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Artwork(
                    member.photoUrl,
                    Modifier.size(96.dp).clip(CircleShape),
                    label = member.name.split(" ").mapNotNull { it.firstOrNull() }.take(2).joinToString(""),
                )
                Text(
                    member.name,
                    Modifier.padding(top = 8.dp),
                    color = Tokens.Text,
                    fontSize = 20.sp,
                    lineHeight = 26.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
