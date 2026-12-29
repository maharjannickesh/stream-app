package com.nickesh.streamapp

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import com.nickesh.streamapp.ui.theme.Outfit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.nickesh.streamapp.config.AppConfig
import com.nickesh.streamapp.config.Config
import com.nickesh.streamapp.data.HomeCache
import com.nickesh.streamapp.data.HomeRepository
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.ProviderCatalog
import com.nickesh.streamapp.data.ResumeItem
import com.nickesh.streamapp.data.ResumeStore
import com.nickesh.streamapp.data.ServicesRepository
import com.nickesh.streamapp.data.TitleSource
import com.nickesh.streamapp.data.TmdbClient
import com.nickesh.streamapp.data.XtreamClient
import com.nickesh.streamapp.data.movieResume
import com.nickesh.streamapp.home.HomeScreen
import com.nickesh.streamapp.home.HomeViewModel
import com.nickesh.streamapp.home.MenuItem
import com.nickesh.streamapp.nav.Navigator
import com.nickesh.streamapp.nav.Screen
import com.nickesh.streamapp.nav.sectionOf
import com.nickesh.streamapp.player.PlayerScreen
import com.nickesh.streamapp.services.CategoryScreen
import com.nickesh.streamapp.services.CategoryViewModel
import com.nickesh.streamapp.services.GenreGridScreen
import com.nickesh.streamapp.services.GenreViewModel
import com.nickesh.streamapp.services.SearchScreen
import com.nickesh.streamapp.services.SearchViewModel
import com.nickesh.streamapp.title.TitleScreen
import com.nickesh.streamapp.title.TitleViewModel
import com.nickesh.streamapp.ui.PlaceholderScreen
import com.nickesh.streamapp.ui.settings.SettingsScreen
import com.nickesh.streamapp.ui.settings.SetupScreen
import com.nickesh.streamapp.ui.settings.accountChanged
import com.nickesh.streamapp.ui.settings.needsRebuild
import com.nickesh.streamapp.ui.settings.serverChanged
import java.io.File
import okhttp3.OkHttpClient

private const val DESIGN_WIDTH = 1920f

/** Holds the screen stack across activity recreation. */
class NavViewModel : ViewModel() {
    val navigator = Navigator()
}

class MainActivity : ComponentActivity() {
    private val http by lazy { OkHttpClient() }
    // What the clients below are built from. A change to it rebuilds the activity.
    private lateinit var config: AppConfig
    private val tmdb by lazy { TmdbClient(http, config.tmdbKey) }
    private val xtream by lazy {
        XtreamClient(http, config.xtreamHost, config.xtreamUser, config.xtreamPass)
    }
    private val nav: NavViewModel by viewModels()
    private val resumeStore by lazy { ResumeStore(applicationContext.cacheDir) }
    private val catalog by lazy { ProviderCatalog(xtream, applicationContext.cacheDir) }
    // Per activity, so a rebuild for another account drops the matcher it has cached.
    private val services by lazy {
        // Locals, so the retained view models hold the clients and not the activity.
        val client = tmdb
        val cat = catalog
        val source = object : TitleSource {
            override suspend fun trending(kind: Kind) = client.trending(kind)
            override suspend fun discover(kind: Kind, genreId: Int, page: Int) =
                client.discover(kind, genreId, page)
            override suspend fun search(kind: Kind, query: String, page: Int) =
                client.search(kind, query, page)
        }
        ServicesRepository(source, entriesProvider = { cat.entries() })
    }
    private val home: HomeViewModel by viewModels {
        viewModelFactory {
            initializer {
                val repository = HomeRepository(tmdb, catalog)
                // Not the activity's: the view model outlives it.
                val resolver = applicationContext.contentResolver
                HomeViewModel(
                    repository::load,
                    tmdb::details,
                    cache = HomeCache(applicationContext.cacheDir),
                    resumeStore = resumeStore,
                    reduceMotion = {
                        Settings.Global.getFloat(
                            resolver,
                            Settings.Global.ANIMATOR_DURATION_SCALE,
                            1f,
                        ) == 0f
                    },
                )
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Config.init(applicationContext)
        config = Config.current()
        setContent { DesignCanvas { Root() } }
    }

    /** Setup until there are credentials, and a rebuild when they change, whoever saved them. */
    @Composable
    private fun Root() {
        val current by Config.flow.collectAsStateWithLifecycle()
        when {
            needsRebuild(config, current) -> LaunchedEffect(current) { rebuild(current) }
            !current.isConfigured -> SetupScreen(http)
            else -> Screens()
        }
    }

    private fun rebuild(new: AppConfig) {
        if (accountChanged(config, new)) {
            // Titles and stream ids from the old account would not play on the new one.
            val stale = mutableListOf("provider_catalog.json", "home_content.json")
            // Another server numbers its streams differently; the same one keeps progress.
            if (serverChanged(config, new)) stale += "resume.json"
            stale.forEach { File(applicationContext.cacheDir, it).delete() }
        }
        // recreate() alone would keep the view models, and the old clients inside them.
        viewModelStore.clear()
        recreate()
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
        // Only section pages draw the nav, so the fallback is never seen.
        val section = sectionOf(top) ?: MenuItem.HOME
        val open = { title: PlayableTitle -> navigator.push(Screen.Title(title)) }

        val back: () -> Unit = { if (navigator.pop()) saved.removeState(stateKey(top)) }
        val play = { url: String, label: String, resume: ResumeItem? ->
            navigator.push(Screen.Player(url, label, resume))
        }
        // The slideshow's Play. A series has no one thing to play, so it opens its page.
        val playSlide = { title: PlayableTitle ->
            when (title.summary.kind) {
                Kind.MOVIE -> title.sources.firstOrNull()
                    ?.let { play(xtream.movieUrl(it), title.summary.title, movieResume(title.summary, it)) }
                    ?: Unit
                Kind.SERIES -> open(title)
            }
        }

        val search: () -> Unit = {
            when (section) {
                MenuItem.MOVIES -> navigator.openSearch(Kind.MOVIE)
                MenuItem.SERIES -> navigator.openSearch(Kind.SERIES)
                // Live TV search is not built yet.
                else -> Unit
            }
        }

        // Back unstacks, then goes Home from another section, and only on Home leaves the app.
        BackHandler(enabled = stack.size > 1 || section != MenuItem.HOME) {
            if (stack.size > 1) back() else navigator.selectSection(MenuItem.HOME)
        }
        saved.SaveableStateProvider(stateKey(top)) {
            when (top) {
                Screen.Home -> HomeScreen(
                    home,
                    onOpenTitle = open,
                    onPlay = playSlide,
                    onResume = { item ->
                        play(xtream.resumeUrl(item.kind, item.streamId, item.container), item.title, item)
                    },
                    active = section,
                    onSelect = navigator::selectSection,
                )
                Screen.Settings -> SettingsScreen(http, onSelect = navigator::selectSection)
                Screen.Setup -> SetupScreen(http)
                is Screen.Title -> key(stateKey(top)) {
                    TitleScreen(titleViewModel(top.title), onPlay = play, onTrailer = ::openTrailer)
                }
                is Screen.Placeholder -> PlaceholderScreen(
                    active = section,
                    onSelect = navigator::selectSection,
                    onSearch = search,
                )
                is Screen.Category -> key(stateKey(top)) {
                    CategoryScreen(
                        vm = categoryViewModel(top.kind),
                        active = section,
                        menuFocus = remember { FocusRequester() },
                        onSelect = navigator::selectSection,
                        onSearch = search,
                        onOpenTitle = open,
                        onPlay = playSlide,
                        onSeeAll = { id, name -> navigator.openGenre(top.kind, id, name) },
                    )
                }
                is Screen.Genre -> key(stateKey(top)) {
                    GenreGridScreen(
                        name = top.name,
                        vm = genreViewModel(top.kind, top.genreId),
                        active = section,
                        menuFocus = remember { FocusRequester() },
                        onSelect = navigator::selectSection,
                        onSearch = search,
                        onOpenTitle = open,
                        onBack = back,
                    )
                }
                is Screen.Search -> key(stateKey(top)) {
                    SearchScreen(
                        vm = searchViewModel(top.kind),
                        active = section,
                        menuFocus = remember { FocusRequester() },
                        onSelect = navigator::selectSection,
                        onOpenTitle = open,
                        onBack = back,
                    )
                }
                is Screen.Player ->
                    PlayerScreen(top.url, top.label, top.resume, resumeStore, onExit = back)
            }
        }
    }

    private fun openTrailer(youtubeKey: String) {
        val url = Uri.parse("https://www.youtube.com/watch?v=${Uri.encode(youtubeKey)}")
        try {
            startActivity(Intent(Intent.ACTION_VIEW, url))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No app available to play the trailer.", Toast.LENGTH_LONG).show()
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

    @Composable
    private fun categoryViewModel(kind: Kind): CategoryViewModel =
        viewModel(key = stateKey(Screen.Category(kind))) {
            // Not the activity's: the view model outlives it.
            val resolver = applicationContext.contentResolver
            CategoryViewModel(
                kind,
                load = services::categoryHome,
                loadDetails = tmdb::details,
                reduceMotion = {
                    Settings.Global.getFloat(
                        resolver,
                        Settings.Global.ANIMATOR_DURATION_SCALE,
                        1f,
                    ) == 0f
                },
            )
        }

    @Composable
    private fun genreViewModel(kind: Kind, genreId: Int): GenreViewModel =
        // The name is only the heading, so it is no part of the key.
        viewModel(key = stateKey(Screen.Genre(kind, genreId, name = ""))) {
            GenreViewModel(kind, genreId, page = services::genrePage)
        }

    @Composable
    private fun searchViewModel(kind: Kind): SearchViewModel =
        viewModel(key = stateKey(Screen.Search(kind))) {
            SearchViewModel(kind, search = services::search)
        }
}

private fun stateKey(screen: Screen): String = when (screen) {
    Screen.Home -> "home"
    is Screen.Title -> "title-${screen.title.summary.kind}-${screen.title.summary.tmdbId}"
    is Screen.Placeholder -> "placeholder-${screen.item}"
    is Screen.Category -> "category-${screen.kind}"
    is Screen.Genre -> "genre-${screen.kind}-${screen.genreId}"
    is Screen.Search -> "search-${screen.kind}"
    Screen.Settings -> "settings"
    Screen.Setup -> "setup"
    is Screen.Player -> "player"
}

/** Makes one dp one pixel of the 1920x1080 design, whatever density the TV reports. */
@Composable
private fun DesignCanvas(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = Density(constraints.maxWidth / DESIGN_WIDTH, LocalDensity.current.fontScale)
        CompositionLocalProvider(
            LocalDensity provides density,
            // App-wide default typeface (Outfit); Text calls that set no family inherit it.
            LocalTextStyle provides LocalTextStyle.current.merge(TextStyle(fontFamily = Outfit)),
            content = content,
        )
    }
}
