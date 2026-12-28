package com.nickesh.streamapp

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.nickesh.streamapp.data.HomeRepository
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.ProviderCatalog
import com.nickesh.streamapp.data.TmdbClient
import com.nickesh.streamapp.data.XtreamClient
import com.nickesh.streamapp.home.HomeScreen
import com.nickesh.streamapp.home.HomeViewModel
import com.nickesh.streamapp.nav.Navigator
import com.nickesh.streamapp.nav.Screen
import com.nickesh.streamapp.title.TitleScreen
import com.nickesh.streamapp.title.TitleViewModel
import okhttp3.OkHttpClient

private const val DESIGN_WIDTH = 1920f

/** Holds the screen stack across activity recreation. */
class NavViewModel : ViewModel() {
    val navigator = Navigator()
}

class MainActivity : ComponentActivity() {
    private val http by lazy { OkHttpClient() }
    private val tmdb by lazy { TmdbClient(http, BuildConfig.TMDB_KEY) }
    private val xtream by lazy {
        XtreamClient(http, BuildConfig.XTREAM_HOST, BuildConfig.XTREAM_USER, BuildConfig.XTREAM_PASS)
    }
    private val nav: NavViewModel by viewModels()
    private val home: HomeViewModel by viewModels {
        viewModelFactory {
            initializer {
                val repository = HomeRepository(tmdb, ProviderCatalog(xtream, applicationContext.cacheDir))
                HomeViewModel(repository::load, tmdb::details)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { DesignCanvas { Screens() } }
    }

    /**
     * Draws only the top of the stack. A covered screen leaves the composition, which is what stops
     * the home screen's clock while another one is up.
     */
    @Composable
    private fun Screens() {
        val navigator = nav.navigator
        val stack by navigator.stack.collectAsStateWithLifecycle()
        // Keeps each screen's scroll positions for when it is uncovered again.
        val saved = rememberSaveableStateHolder()
        val top = stack.last()
        val open = { title: PlayableTitle -> navigator.push(Screen.Title(title)) }

        BackHandler(enabled = stack.size > 1) {
            if (navigator.pop()) saved.removeState(stateKey(top))
        }
        saved.SaveableStateProvider(stateKey(top)) {
            when (top) {
                // Playing and the menu do nothing until their screens exist.
                Screen.Home -> HomeScreen(home, onOpenTitle = open, onPlay = {}, onMenu = {})
                is Screen.Title -> key(stateKey(top)) {
                    TitleScreen(titleViewModel(top.title), onPlay = { _, _ -> }, onTrailer = {})
                }
                is Screen.Placeholder, is Screen.Player -> Unit
            }
        }
    }

    @Composable
    private fun titleViewModel(title: PlayableTitle): TitleViewModel =
        viewModel(key = stateKey(Screen.Title(title))) {
            TitleViewModel(
                title,
                loadDetails = tmdb::details,
                loadSeason = tmdb::season,
                loadEpisodes = xtream::seriesEpisodes,
                movieUrl = xtream::movieUrl,
                episodeUrl = xtream::episodeUrl,
            )
        }
}

private fun stateKey(screen: Screen): String = when (screen) {
    Screen.Home -> "home"
    is Screen.Title -> "title-${screen.title.summary.kind}-${screen.title.summary.tmdbId}"
    is Screen.Placeholder -> "placeholder-${screen.item}"
    is Screen.Player -> "player"
}

/** Makes one dp one pixel of the 1920x1080 design, whatever density the TV reports. */
@Composable
private fun DesignCanvas(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = Density(constraints.maxWidth / DESIGN_WIDTH, LocalDensity.current.fontScale)
        CompositionLocalProvider(LocalDensity provides density, content = content)
    }
}
