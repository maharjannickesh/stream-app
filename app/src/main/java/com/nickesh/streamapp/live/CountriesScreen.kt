package com.nickesh.streamapp.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nickesh.streamapp.data.LiveNaming
import com.nickesh.streamapp.data.Region
import com.nickesh.streamapp.ui.glass
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable

private const val COLUMNS = 7

/** [regions], in the order given, as a grid of tiles under [title]. */
@Composable
fun CountriesScreen(
    title: String,
    regions: List<Region>,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
) {
    val focus = remember { PageFocus() }
    LivePage(title, focus, ready = regions.isNotEmpty(), failed = false, onBack = onBack) {
        if (regions.isEmpty()) {
            PageMessage("No countries to show yet.")
        } else {
            LiveGrid(regions, key = { it.code }, columns = COLUMNS, focus = focus) { region, modifier ->
                CountryTile(region, modifier) { onOpen(region.code) }
            }
        }
    }
}

/**
 * [CountriesScreen] of the regions that [shows] once [vm] has them, and its loading and failure
 * until then.
 */
@Composable
fun CountriesPage(
    title: String,
    vm: LiveLoadViewModel<List<Region>>,
    shows: (Region) -> Boolean,
    onOpen: (String) -> Unit,
    onBack: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val focus = remember { PageFocus() }
    when (val current = state) {
        is Loaded.Ready -> CountriesScreen(title, current.value.filter(shows), onOpen, onBack)
        Loaded.Loading -> LivePage(title, focus, ready = false, failed = false, onBack = onBack) {
            PageLoading()
        }
        Loaded.Failed -> LivePage(title, focus, ready = false, failed = true, onBack = onBack) {
            PageFailure(title, focus, vm::retry)
        }
    }
}

@Composable
private fun CountryTile(region: Region, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(Tokens.CardRadius)
    val count = region.channelCount?.let { counted(it, "channel", "channels") }
        ?: counted(region.categoryCount, "category", "categories")
    Column(
        modifier
            .size(220.dp, 150.dp)
            .tvFocusable(shape, shadow = false, onClick = onClick)
            .glass(shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(LiveNaming.flag(region.code), color = Tokens.Text, fontSize = 40.sp)
        Text(
            region.name,
            color = Tokens.Text,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(count, color = Tokens.TextSecondary, fontSize = 18.sp, maxLines = 1)
    }
}

internal fun counted(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"
