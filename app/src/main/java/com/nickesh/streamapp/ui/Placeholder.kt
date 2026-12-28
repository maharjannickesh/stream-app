package com.nickesh.streamapp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.nickesh.streamapp.ui.theme.Tokens

const val NO_DESCRIPTION = "No description available."

/** Artwork over its own stand-in, which shows while loading, on failure and when there is no url. */
@Composable
fun Artwork(url: String?, modifier: Modifier = Modifier, label: String? = null) {
    Box(modifier.background(Tokens.Surface), contentAlignment = Alignment.Center) {
        if (label != null) {
            Text(
                label,
                color = Tokens.TextSecondary,
                fontSize = 24.sp,
                lineHeight = 30.sp,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(12.dp),
            )
        }
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

/** An empty block standing where content is still loading. */
@Composable
fun SkeletonBlock(modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(Tokens.CardRadius)).background(Tokens.Surface))
}
