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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nickesh.streamapp.data.Continent
import com.nickesh.streamapp.data.Region
import com.nickesh.streamapp.data.groupByContinent
import com.nickesh.streamapp.ui.glass
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.ui.tvFocusable

private const val TITLE = "Countries"
private const val COLUMNS = 4

/** The continents there are regions in, as a grid of tiles. */
@Composable
fun ContinentsScreen(regions: List<Region>, onOpen: (Continent) -> Unit, onBack: () -> Unit) {
    val focus = remember { PageFocus() }
    val continents = remember(regions) { groupByContinent(regions) }
    LivePage(TITLE, focus, ready = continents.isNotEmpty(), failed = false, onBack = onBack) {
        if (continents.isEmpty()) {
            PageMessage("No countries to show yet.")
        } else {
            LiveGrid(continents, key = { it.first.name }, columns = COLUMNS, focus = focus) { group, modifier ->
                val (continent, found) = group
                ContinentTile(continent, found.size, modifier) { onOpen(continent) }
            }
        }
    }
}

/** [ContinentsScreen] once [vm] has the regions, and its loading and failure until then. */
@Composable
fun ContinentsPage(
    vm: LiveLoadViewModel<List<Region>>,
    onOpen: (Continent) -> Unit,
    onBack: () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val focus = remember { PageFocus() }
    when (val current = state) {
        is Loaded.Ready -> ContinentsScreen(current.value, onOpen, onBack)
        Loaded.Loading -> LivePage(TITLE, focus, ready = false, failed = false, onBack = onBack) {
            PageLoading()
        }
        Loaded.Failed -> LivePage(TITLE, focus, ready = false, failed = true, onBack = onBack) {
            PageFailure(TITLE, focus, vm::retry)
        }
    }
}

@Composable
private fun ContinentTile(
    continent: Continent,
    countries: Int,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(Tokens.CardRadius)
    Column(
        modifier
            .size(360.dp, 200.dp)
            .tvFocusable(shape, shadow = false, onClick = onClick)
            .glass(shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(continent.glyph, color = Tokens.Text, fontSize = 56.sp)
        Text(
            continent.display,
            color = Tokens.Text,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Text(
            counted(countries, "country", "countries"),
            color = Tokens.TextSecondary,
            fontSize = 20.sp,
            maxLines = 1,
        )
    }
}
