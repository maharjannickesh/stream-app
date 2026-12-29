package com.nickesh.streamapp.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nickesh.streamapp.companion.CompanionCard
import com.nickesh.streamapp.config.AppConfig
import com.nickesh.streamapp.config.Config
import com.nickesh.streamapp.data.Continent
import com.nickesh.streamapp.data.DEFAULT_LIVE_REGIONS
import com.nickesh.streamapp.data.LiveNaming
import com.nickesh.streamapp.data.Region
import com.nickesh.streamapp.data.groupByContinent
import com.nickesh.streamapp.home.MenuItem
import com.nickesh.streamapp.home.NavHeight
import com.nickesh.streamapp.home.TopMenu
import com.nickesh.streamapp.live.LiveLoadViewModel
import com.nickesh.streamapp.live.Loaded
import com.nickesh.streamapp.refresh.RefreshState
import com.nickesh.streamapp.ui.PillButton
import com.nickesh.streamapp.ui.theme.Tokens
import okhttp3.OkHttpClient

/** The width of the form; the room to its right is for the phone-pairing card. */
internal val FormWidth = 1254.dp

@Composable
fun SettingsScreen(
    http: OkHttpClient,
    regions: LiveLoadViewModel<List<Region>>,
    onSelect: (MenuItem) -> Unit,
    refreshState: RefreshState,
    onUpdateLibrary: () -> Unit,
) {
    val config by Config.flow.collectAsStateWithLifecycle()
    val menuFocus = remember { FocusRequester() }
    val firstField = remember { FocusRequester() }

    // As on the other pages, focus starts on the page's own pill.
    LaunchedEffect(Unit) {
        withFrameNanos {}
        menuFocus.requestFocus()
    }

    Box(Modifier.fillMaxSize().background(Tokens.Background)) {
        Column(
            Modifier
                .padding(top = NavHeight)
                .verticalScroll(rememberScrollState())
                // Inside the scroll, so a focused row's ring is not clipped.
                .padding(start = Tokens.SafeH, end = 16.dp, top = 6.dp, bottom = Tokens.SafeV),
        ) {
            Text("Settings", color = Tokens.Text, fontSize = 46.sp, fontWeight = FontWeight.SemiBold)
            CredentialForm(
                saved = config,
                http = http,
                saveLabel = "Save",
                showSubtitles = true,
                firstFocus = firstField,
                onSave = Config::update,
                modifier = Modifier.width(FormWidth),
                onUp = { menuFocus.requestFocus() },
            )
            LibrarySection(refreshState, onUpdateLibrary, Modifier.width(FormWidth))
            LiveRegions(config, regions, Modifier.width(FormWidth))
        }
        CompanionCard(
            "Edit on your phone",
            "Scan to open this form in your phone's browser — the easy way to paste a long key.",
            Modifier.align(Alignment.TopEnd).padding(top = NavHeight + 18.dp, end = Tokens.SafeH),
        )
        TopMenu(
            active = MenuItem.SETTINGS,
            menuFocus = menuFocus,
            onSelect = onSelect,
            onFocused = {},
            onDown = { firstField.requestFocus() },
        )
    }
}

/** Fetches the provider's library again, leaving what the user has saved. */
@Composable
private fun LibrarySection(state: RefreshState, onUpdate: () -> Unit, modifier: Modifier) {
    Column(modifier.padding(top = 13.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Section("Library")
        Text(
            "Fetches the latest movies, series and channels from your provider. " +
                "Your watch history and favourites are kept.",
            color = Tokens.TextSecondary,
            fontSize = 18.sp,
        )
        PillButton(updateLibraryLabel(state), onClick = onUpdate)
    }
}

/** The continents that start open: those with a region that is on. */
internal fun initiallyExpandedContinents(
    groups: List<Pair<Continent, List<Region>>>,
    chosen: Set<String>,
): Set<Continent> =
    groups.filter { (_, regions) -> regions.any { it.code in chosen } }.map { it.first }.toSet()

/**
 * The provider's regions under their continents, each turned on or off with OK. A change is saved
 * at once.
 */
@Composable
private fun LiveRegions(
    config: AppConfig,
    vm: LiveLoadViewModel<List<Region>>,
    modifier: Modifier,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val chosen = config.liveRegions.ifEmpty { DEFAULT_LIVE_REGIONS }
    Column(modifier.padding(top = 13.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Section("Live TV regions")
        Text(
            "Saved as you choose. With none on, the defaults are shown.",
            color = Tokens.TextSecondary,
            fontSize = 18.sp,
        )
        when (val current = state) {
            Loaded.Loading -> Text("Loading regions…", color = Tokens.TextSecondary, fontSize = 22.sp)
            Loaded.Failed -> {
                Text("Couldn't load regions.", color = Tokens.Text, fontSize = 22.sp)
                PillButton("Retry", onClick = vm::retry)
            }
            is Loaded.Ready -> {
                val groups = remember(current.value) { groupByContinent(current.value) }
                // Seeded once, so turning a region on or off leaves the groups as they are.
                var expanded by remember {
                    mutableStateOf(initiallyExpandedContinents(groups, chosen.toSet()))
                }
                groups.forEach { (continent, regions) ->
                    val open = continent in expanded
                    key(continent) {
                        ContinentRow(
                            continent,
                            on = regions.count { it.code in chosen },
                            total = regions.size,
                            expanded = open,
                        ) { expanded = if (open) expanded - continent else expanded + continent }
                        if (open) {
                            regions.forEach { region ->
                                key(region.code) {
                                    RegionRow(region, on = region.code in chosen) {
                                        // Read at the press, so nothing saved since this was drawn is undone.
                                        val latest = Config.current()
                                        val selected = latest.liveRegions.ifEmpty { DEFAULT_LIVE_REGIONS }
                                        Config.update(
                                            latest.copy(liveRegions = liveRegionsAfterToggle(selected, region.code)),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A continent's header: how many of its regions are on; OK shows or hides them. */
@Composable
private fun ContinentRow(
    continent: Continent,
    on: Int,
    total: Int,
    expanded: Boolean,
    onClick: () -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        FieldFrame(
            "${continent.glyph}  ${continent.display}",
            Modifier.weight(1f).fieldFocusable(onClick),
        ) {
            Box(Modifier.weight(1f))
            Text(
                "$on of $total on",
                Modifier.padding(end = 32.dp),
                color = if (on > 0) Tokens.Success else Tokens.TextSecondary,
                fontSize = 18.sp,
            )
            // As wide as a region's On/Off, so the columns line up.
            Text(
                if (expanded) "▾" else "▸",
                Modifier.width(70.dp),
                color = Tokens.TextSecondary,
                fontSize = 22.sp,
            )
        }
        Box(Modifier.width(AsideWidth))
    }
}

@Composable
private fun RegionRow(region: Region, on: Boolean, onClick: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        FieldFrame(
            "${LiveNaming.flag(region.code)}  ${region.code}",
            Modifier.weight(1f).fieldFocusable(onClick),
        ) {
            Text(
                region.name,
                Modifier.weight(1f),
                color = Tokens.Text,
                fontSize = 24.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                region.channelCount?.let { if (it == 1) "1 channel" else "$it channels" }
                    ?: region.categoryCount.let { if (it == 1) "1 category" else "$it categories" },
                Modifier.padding(end = 32.dp),
                color = Tokens.TextSecondary,
                fontSize = 18.sp,
            )
            Text(
                if (on) "✓ On" else "Off",
                Modifier.width(70.dp),
                color = if (on) Tokens.Success else Tokens.TextSecondary,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Box(Modifier.width(AsideWidth))
    }
}
