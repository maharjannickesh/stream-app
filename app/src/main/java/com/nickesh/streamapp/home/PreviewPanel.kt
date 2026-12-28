package com.nickesh.streamapp.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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

/**
 * Read-only preview of [title], so nothing here takes focus. [details] arrives after the panel is
 * already up and fills in the cast and season count.
 */
@Composable
fun PreviewPanel(title: PlayableTitle, details: TitleDetails?, modifier: Modifier = Modifier) {
    val summary = title.summary
    Box(modifier) {
        Artwork(summary.backdropUrl, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Tokens.Background.copy(alpha = 0.82f)))
        Box(
            Modifier.fillMaxWidth().height(120.dp)
                .background(Brush.verticalGradient(listOf(Tokens.Background, Tokens.Background.copy(alpha = 0f)))),
        )
        Column(
            Modifier.fillMaxSize().padding(start = Tokens.SafeH, end = Tokens.SafeH, top = 16.dp),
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
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
            val cast = details?.cast.orEmpty().take(CAST_SHOWN)
            if (cast.isNotEmpty()) Cast(cast)
        }
        Text(
            "Press OK for more",
            Modifier.align(Alignment.BottomEnd).padding(end = Tokens.SafeH, bottom = Tokens.SafeV),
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
