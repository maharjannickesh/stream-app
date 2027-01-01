package com.nickesh.streamapp

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.nickesh.streamapp.ui.theme.Outfit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.nickesh.streamapp.config.AppConfig
import com.nickesh.streamapp.config.Config
import com.nickesh.streamapp.data.AdultGate
import com.nickesh.streamapp.data.BrowseCache
import com.nickesh.streamapp.data.CatalogIndex
import com.nickesh.streamapp.data.Channel
import com.nickesh.streamapp.data.Continent
import com.nickesh.streamapp.data.continentOf
import com.nickesh.streamapp.data.HomeCache
import com.nickesh.streamapp.data.HomeLoad
import com.nickesh.streamapp.data.HomeRepository
import com.nickesh.streamapp.data.DEFAULT_LIVE_REGIONS
import com.nickesh.streamapp.data.FavoritesStore
import com.nickesh.streamapp.data.Kind
import com.nickesh.streamapp.data.LiveCatalog
import com.nickesh.streamapp.data.LiveRepository
import com.nickesh.streamapp.data.PlayableTitle
import com.nickesh.streamapp.data.ProviderCatalog
import com.nickesh.streamapp.data.RecentSearchStore
import com.nickesh.streamapp.data.RecentsStore
import com.nickesh.streamapp.data.Region
import com.nickesh.streamapp.data.ResumeItem
import com.nickesh.streamapp.data.ResumeKind
import com.nickesh.streamapp.data.ResumeStore
import com.nickesh.streamapp.data.SubtitleCache
import com.nickesh.streamapp.data.ServicesRepository
import com.nickesh.streamapp.data.TitleSource
import com.nickesh.streamapp.data.TitleSummary
import com.nickesh.streamapp.data.TmdbClient
import com.nickesh.streamapp.data.WatchlistState
import com.nickesh.streamapp.data.WatchlistStore
import com.nickesh.streamapp.data.XtreamClient
import com.nickesh.streamapp.data.byPreferredLanguage
import com.nickesh.streamapp.data.clearForAccountChange
import com.nickesh.streamapp.data.defaultSource
import com.nickesh.streamapp.data.movieResume
import com.nickesh.streamapp.home.HomeScreen
import com.nickesh.streamapp.home.HomeViewModel
import com.nickesh.streamapp.home.MenuItem
import com.nickesh.streamapp.home.NavHeight
import com.nickesh.streamapp.home.key
import com.nickesh.streamapp.live.ContinentsPage
import com.nickesh.streamapp.live.CountriesPage
import com.nickesh.streamapp.live.LiveCountryScreen
import com.nickesh.streamapp.live.LiveGridViewModel
import com.nickesh.streamapp.live.LiveHome
import com.nickesh.streamapp.live.LiveLoadViewModel
import com.nickesh.streamapp.live.LiveSectionScreen
import com.nickesh.streamapp.live.LiveScreen
import com.nickesh.streamapp.live.LiveSearchViewModel
import com.nickesh.streamapp.live.LiveViewModel
import com.nickesh.streamapp.live.freshKey
import com.nickesh.streamapp.nav.Navigator
import com.nickesh.streamapp.nav.Screen
import com.nickesh.streamapp.nav.sectionOf
import com.nickesh.streamapp.player.PlaybackExtras
import com.nickesh.streamapp.player.PlayerScreen
import com.nickesh.streamapp.player.PlayerSource
import com.nickesh.streamapp.player.episodeSourcesFrom
import com.nickesh.streamapp.player.movieSources
import com.nickesh.streamapp.player.movieSourcesFrom
import com.nickesh.streamapp.player.nextEpisodeFrom
import com.nickesh.streamapp.refresh.Notice
import com.nickesh.streamapp.refresh.NoticePill
import com.nickesh.streamapp.refresh.PROACTIVE_THRESHOLD_MS
import com.nickesh.streamapp.refresh.RefreshChime
import com.nickesh.streamapp.refresh.RefreshDonePill
import com.nickesh.streamapp.refresh.RefreshState
import com.nickesh.streamapp.refresh.RefreshViewModel
import com.nickesh.streamapp.refresh.gateNotices
import com.nickesh.streamapp.refresh.shouldRefreshOnResume
import com.nickesh.streamapp.screensaver.KeyOutcome
import com.nickesh.streamapp.screensaver.Screensaver
import com.nickesh.streamapp.screensaver.ScreensaverController
import com.nickesh.streamapp.services.CategoryScreen
import com.nickesh.streamapp.services.CategoryViewModel
import com.nickesh.streamapp.services.GenreGridScreen
import com.nickesh.streamapp.services.GenreViewModel
import com.nickesh.streamapp.services.REFRESH_TOAST_MS
import com.nickesh.streamapp.services.RefreshToast
import com.nickesh.streamapp.services.RefreshToastView
import com.nickesh.streamapp.services.SearchViewModel
import com.nickesh.streamapp.title.MAX_SOURCES_TRIED
import com.nickesh.streamapp.title.TitleScreen
import com.nickesh.streamapp.title.TitleViewModel
import com.nickesh.streamapp.ui.CardMenuHost
import com.nickesh.streamapp.ui.LocalCardMenu
import com.nickesh.streamapp.ui.LocalWatchlist
import com.nickesh.streamapp.ui.rememberCardMenuController
import com.nickesh.streamapp.ui.settings.SettingsScreen
import com.nickesh.streamapp.ui.settings.SetupScreen
import com.nickesh.streamapp.ui.settings.accountChanged
import com.nickesh.streamapp.ui.settings.needsRebuild
import com.nickesh.streamapp.ui.settings.regionsSignature
import com.nickesh.streamapp.ui.settings.serverChanged
import com.nickesh.streamapp.ui.settings.shouldClearLiveSaves
import com.nickesh.streamapp.ui.theme.Tokens
import com.nickesh.streamapp.watchnext.WatchNextPublisher
import com.nickesh.streamapp.watchnext.resumeItemFor
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

private const val DESIGN_WIDTH = 1920f
// Twelve rows of a live grid.
private const val LIVE_PAGE_SIZE = 60
private const val IDLE_CHECK_MS = 15_000L

/** True while the screensaver covers the screens, which stay composed and would go on playing. */
val LocalPreviewsPaused = compositionLocalOf { false }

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
    private var openingSaved: Job? = null
    private var savedNotice by mutableStateOf<String?>(null)
    private val screensaver = ScreensaverController(SystemClock::elapsedRealtime)
    private val resumeStore by lazy { ResumeStore(applicationContext.cacheDir) }
    private val subtitleCache by lazy {
        // A local, as the home view model holds this cache and must not hold the activity.
        // A limit on the whole download, so a trickling server cannot stall the pick.
        val client = http.newBuilder().callTimeout(10, TimeUnit.SECONDS).build()
        SubtitleCache(
            File(applicationContext.cacheDir, "subs"),
            fetch = { url ->
                runCatching {
                    client.newCall(Request.Builder().url(url).build()).execute().use {
                        if (it.isSuccessful) it.body?.bytes() else null
                    }
                }.getOrNull()
            },
        )
    }
    // One of each: a store locks only against itself.
    private val favoritesStore by lazy { FavoritesStore(applicationContext.cacheDir) }
    private val recentsStore by lazy { RecentsStore(applicationContext.cacheDir) }
    // In files, not the cache: it is picked by hand and nothing could fetch it again.
    private val watchlistStore by lazy { WatchlistStore(applicationContext.filesDir) }
    private val watchlist by lazy { WatchlistState(watchlistStore, lifecycleScope) }
    // With the files, not the cache, so clearing the cache keeps them.
    private val recentSearchStore by lazy {
        RecentSearchStore(File(applicationContext.filesDir, "recent_searches.json"))
    }
    private val catalog by lazy { ProviderCatalog(xtream, applicationContext.cacheDir) }
    // One index shared by Home and the browse sections, so the catalog is read and indexed once per
    // account rather than once per screen: two builds at once thrash a low-memory TV into swap.
    private val catalogIndex by lazy {
        val cat = catalog
        CatalogIndex(
            entries = { cat.entries() },
            snapshotFile = File(applicationContext.cacheDir, "provider_catalog.json.index"),
            stamp = { cat.stamp() },
            // Keyed to this exact build (BUILD_TIME_MS moves every build), so a code change to the
            // matcher rebuilds the snapshot even though sideloading keeps versionCode at 1.
            appVersion = BuildConfig.VERSION_CODE * 31 + BuildConfig.BUILD_TIME_MS.hashCode(),
        )
    }
    private val titleSource by lazy {
        // A local, so the retained view models hold the client and not the activity.
        val client = tmdb
        object : TitleSource {
            override suspend fun trending(kind: Kind) = client.trending(kind)
            override suspend fun discover(kind: Kind, genreId: Int, page: Int) =
                client.discover(kind, genreId, page)
            override suspend fun search(kind: Kind, query: String, page: Int) =
                client.search(kind, query, page)
        }
    }
    // Per activity, so a rebuild for another account drops the matcher it has cached.
    private val services by lazy {
        ServicesRepository(titleSource, catalogIndex)
    }
    private val browseCache by lazy { BrowseCache(applicationContext.cacheDir) }
    private val liveCatalog by lazy { LiveCatalog(xtream, applicationContext.cacheDir) }
    private val liveRepo by lazy {
        // Locals, as above.
        val client = xtream
        val cat = liveCatalog
        LiveRepository(cat, client, titleSource, ::chosenLiveRegions)
    }
    private val home: HomeViewModel by viewModels {
        viewModelFactory {
            initializer {
                val repository = HomeRepository(tmdb, catalogIndex)
                // Not the activity's: the view model outlives it.
                val resolver = applicationContext.contentResolver
                val subtitles = subtitleCache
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
                    purgeSubtitles = subtitles::purge,
                )
            }
        }
    }

    // One for the whole activity, so there is only ever one run.
    private val refreshVm: RefreshViewModel by viewModels {
        viewModelFactory {
            initializer {
                // Locals: the view model outlives the activity.
                val cat = catalog
                val idx = catalogIndex
                val live = liveCatalog
                RefreshViewModel(
                    refreshCatalog = { cat.refresh() },
                    rebuildIndex = { idx.rebuild(it) },
                    refreshLive = {
                        live.refreshCategories()
                        live.invalidateChannels()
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
        // Also after an account change, which recreates this and may have cleared what was saved.
        WatchNextPublisher(this).sync(resumeStore::inProgress)
        lifecycleScope.launch(Dispatchers.IO) { subtitleCache.sweep() }
        // Not on a restore or a return from Recents, which hand over a link already followed.
        val fromRecents = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromRecents) openResumeLink(intent)
        watchForIdle()
    }

    /** Only while in front: time spent in another app is not time spent idle in this one. */
    private fun watchForIdle() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                screensaver.interacted()
                try {
                    while (true) {
                        delay(IDLE_CHECK_MS)
                        startScreensaverIfIdle()
                    }
                } finally {
                    screensaver.dismiss()
                }
            }
        }
    }

    private fun startScreensaverIfIdle() {
        // Nothing trending to ask for until there is an account.
        val current = Config.current()
        if (!current.isConfigured || needsRebuild(config, current)) return
        // Keys typed on the on-screen keyboard, or into a system panel, never reach this activity.
        val keyboardUp = ViewCompat.getRootWindowInsets(window.decorView)
            ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        if (keyboardUp || !hasWindowFocus()) return screensaver.interacted()
        screensaver.maybeStart(isPlaying = nav.navigator.stack.value.last() is Screen.Player) {
            val content = (home.load.value as? HomeLoad.Ready)?.content
            content?.screensaverTitles?.ifEmpty { content.slides }.orEmpty()
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        screensaver.interacted()
    }

    /** Ahead of the window, so a key that wakes the screen reaches nothing underneath. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val outcome = screensaver.onKey(
            event.keyCode,
            isDown = event.action == KeyEvent.ACTION_DOWN,
            repeat = event.repeatCount,
        )
        if (outcome is KeyOutcome.Open) nav.navigator.push(Screen.Title(outcome.title))
        return if (outcome == KeyOutcome.Pass) super.dispatchKeyEvent(event) else true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openResumeLink(intent)
    }

    /** Plays what a row in the TV's Continue watching points at, or shows Home if it is gone. */
    private fun openResumeLink(intent: Intent) {
        // A launch from the app's icon has no address.
        val link = intent.dataString ?: return
        if (!config.isConfigured) return
        lifecycleScope.launch {
            val item = withContext(Dispatchers.IO) { resumeItemFor(link, resumeStore::find) }
            if (item == null) {
                nav.navigator.selectSection(MenuItem.HOME)
            } else {
                nav.navigator.playFromLink(
                    resumeUrl(item),
                    item.title,
                    item,
                    extrasLoader = extrasLoaderFor(item, emptyList()),
                )
            }
        }
    }

    private fun resumeUrl(item: ResumeItem) =
        xtream.resumeUrl(item.kind, item.streamId, item.container)

    /**
     * Only a play that can be resumed, and came without its copies, has its copies and next episode
     * looked up.
     */
    private fun extrasLoaderFor(
        resume: ResumeItem?,
        sources: List<PlayerSource>,
    ): (suspend () -> PlaybackExtras)? {
        if (resume == null || sources.isNotEmpty()) return null
        // Locals: the screen stack outlives the activity.
        val index = catalogIndex
        val client = xtream
        return { playbackExtrasFor(resume, index, client) }
    }

    /** Setup until there are credentials, and a rebuild when they change, whoever saved them. */
    @Composable
    private fun Root() {
        val current by Config.flow.collectAsStateWithLifecycle()
        when {
            needsRebuild(config, current) -> LaunchedEffect(current) { rebuild(current) }
            !current.isConfigured -> SetupScreen(http)
            else -> Box(Modifier.fillMaxSize()) {
                val cardMenu = rememberCardMenuController()
                CompositionLocalProvider(
                    LocalPreviewsPaused provides screensaver.active,
                    LocalWatchlist provides watchlist,
                    LocalCardMenu provides cardMenu,
                ) { Screens() }
                CardMenuHost(cardMenu)
                ScreensaverOverlay()
            }
        }
    }

    /** Above everything. A player arriving by a link ends it. */
    @Composable
    private fun ScreensaverOverlay() {
        if (!screensaver.active) return
        val stack by nav.navigator.stack.collectAsStateWithLifecycle()
        if (stack.last() is Screen.Player) {
            LaunchedEffect(Unit) { screensaver.dismiss() }
            return
        }
        val details by home.details.collectAsStateWithLifecycle()
        LaunchedEffect(screensaver.active) {
            if (screensaver.active) home.prefetchDetails(screensaver.titles)
        }
        Screensaver(
            titles = screensaver.titles,
            index = screensaver.index,
            logoOf = { details[it.key]?.logoUrl },
            reduceMotion = reduceMotion(),
            onAdvance = screensaver::advance,
            onDismiss = screensaver::dismiss,
        )
    }

    private fun rebuild(new: AppConfig) {
        // recreate() alone would keep the view models, and the old clients inside them.
        viewModelStore.clear()
        // After the view models, so nothing still queued in one writes old content or an old
        // channel back.
        if (accountChanged(config, new)) {
            clearForAccountChange(applicationContext.cacheDir, serverChanged(config, new))
        }
        if (shouldClearLiveSaves(config, new)) {
            favoritesStore.clear()
            recentsStore.clear()
            // Directly: recreate() would cancel a write still queued.
            watchlistStore.clear()
            Kind.entries.forEach(recentSearchStore::clear)
        }
        recreate()
    }

    /** A library nearly a day old is refreshed behind whatever is on screen. */
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            // No age means no cache yet: the first load fetches it, behind its own loader.
            if (shouldRefreshOnResume(catalog.ageMs(), PROACTIVE_THRESHOLD_MS)) refreshVm.refresh()
        }
    }

    /** Shows and sounds how a refresh the user asked for ended. */
    @Composable
    private fun RefreshResult(modifier: Modifier = Modifier) {
        val chime = remember { RefreshChime(applicationContext) }
        DisposableEffect(chime) { onDispose { chime.release() } }
        RefreshDonePill(
            outcomes = refreshVm.manualOutcome,
            reduceMotion = ::reduceMotion,
            onOutcome = chime::play,
            modifier = modifier,
        )
    }

    /** Confirms each change of the gate, in the same pill as a refresh's result. */
    @Composable
    private fun GateResult(modifier: Modifier = Modifier) {
        val notices = remember { gateNotices(AdultGate.unlocked) }
        NoticePill(notices, ::reduceMotion, modifier) { Notice(it, ring = it.color) }
    }

    private fun reduceMotion(): Boolean =
        Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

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
        val play = { url: String, label: String, resume: ResumeItem?, live: Boolean,
                     sources: List<PlayerSource> ->
            navigator.push(
                Screen.Player(
                    url,
                    label,
                    resume,
                    live,
                    sources = sources,
                    extrasLoader = extrasLoaderFor(resume, sources),
                ),
            )
        }
        // A live channel: nothing to resume, and no seeking. Its URL is only ever built here.
        val playChannel = { ch: Channel ->
            play(xtream.liveUrl(ch.streamId), ch.name, null, true, emptyList())
        }
        // The same URL, for a focused card to play in place.
        val channelPreviewUrl = { ch: Channel -> xtream.liveUrl(ch.streamId) }
        // Films and episodes, which can be sought.
        val playVod = { url: String, label: String, resume: ResumeItem?,
                        sources: List<PlayerSource> ->
            play(url, label, resume, false, sources)
        }
        // The slideshow's Play. A series has no one thing to play, so it opens its page.
        val playSlide = { title: PlayableTitle ->
            when (title.summary.kind) {
                Kind.MOVIE -> title.sources.takeIf { it.isNotEmpty() }
                    ?.let { defaultSource(it, Config.current().maxQuality) }
                    ?.let {
                        val resume = movieResume(title.summary, it)
                        val sources = movieSources(title, xtream::movieUrl)
                        playVod(xtream.movieUrl(it), title.summary.title, resume, sources)
                    }
                    ?: Unit
                Kind.SERIES -> open(title)
            }
        }

        val refreshState by refreshVm.state.collectAsStateWithLifecycle()

        // Back unstacks, then goes Home from another section, and only on Home leaves the app.
        BackHandler(enabled = stack.size > 1 || section != MenuItem.HOME) {
            if (stack.size > 1) back() else navigator.selectSection(MenuItem.HOME)
        }
        Box(Modifier.fillMaxSize()) {
            saved.SaveableStateProvider(stateKey(top)) {
                when (top) {
                    Screen.Home -> HomeScreen(
                        home,
                        onOpenTitle = open,
                        onPlay = playSlide,
                        onResume = { item -> playVod(resumeUrl(item), item.title, item, emptyList()) },
                        onRemoveContinue = { key ->
                            home.removeFromContinue(key)
                            // Or the TV's own row would offer it until the app next starts.
                            WatchNextPublisher(this@MainActivity).remove(key)
                        },
                        onOpenSaved = ::openSaved,
                        active = section,
                        onSelect = navigator::selectSection,
                        refreshed = refreshVm.refreshed,
                        libraryGeneration = { refreshVm.generation },
                    )
                    Screen.Settings -> SettingsScreen(
                        http,
                        regions = countriesViewModel(remember { LiveCatalog.invalidations }),
                        onSelect = navigator::selectSection,
                        refreshState = refreshState,
                        onUpdateLibrary = { refreshVm.refresh(manual = true) },
                    )
                    Screen.Setup -> SetupScreen(http)
                    is Screen.Title -> key(stateKey(top)) {
                        TitleScreen(titleViewModel(top.title), onPlay = playVod, onTrailer = ::openTrailer)
                    }
                    is Screen.Category -> key(stateKey(top)) {
                        CategoryScreen(
                            vm = categoryViewModel(top.kind),
                            searchVm = searchViewModel(top.kind),
                            active = section,
                            menuFocus = remember { FocusRequester() },
                            onSelect = navigator::selectSection,
                            onOpenTitle = open,
                            onPlay = playSlide,
                            onSeeAll = { id, name -> navigator.openGenre(top.kind, id, name) },
                            refreshed = refreshVm.refreshed,
                            libraryGeneration = { refreshVm.generation },
                        )
                    }
                    is Screen.Genre -> key(stateKey(top)) {
                        GenreGridScreen(
                            name = top.name,
                            vm = genreViewModel(top.kind, top.genreId),
                            active = section,
                            menuFocus = remember { FocusRequester() },
                            onSelect = navigator::selectSection,
                            onOpenTitle = open,
                            onBack = back,
                        )
                    }
                    Screen.Live -> {
                        val vm = liveViewModel()
                        LaunchedEffect(vm) {
                            // It may be one kept from before the regions were last changed.
                            vm.refreshShelves()
                            // And channels may have been added since it loaded.
                            vm.revalidate()
                        }
                        LiveScreen(
                            vm = vm,
                            searchVm = liveSearchViewModel(),
                            active = section,
                            onSelect = navigator::selectSection,
                            onPlay = recordingPlayer(playChannel),
                            onOpenCountries = navigator::openCountries,
                            onOpenCountry = navigator::openCountry,
                            onOpenSection = navigator::openSection,
                            previewUrl = channelPreviewUrl,
                        )
                    }
                    Screen.LiveCountries -> ContinentsPage(
                        vm = countriesViewModel(remember { LiveCatalog.invalidations }),
                        onOpen = { navigator.openContinent(it.name) },
                        onBack = back,
                    )
                    is Screen.LiveContinent -> key(stateKey(top)) {
                        val continent = Continent.valueOf(top.continent)
                        CountriesPage(
                            title = continent.display,
                            vm = countriesViewModel(remember { LiveCatalog.invalidations }),
                            shows = { continentOf(it.code) == continent },
                            onOpen = navigator::openCountry,
                            onBack = back,
                        )
                    }
                    is Screen.LiveCountry -> key(stateKey(top)) {
                        // A local: the view model that keeps this outlives the activity.
                        val repo = liveRepo
                        val region = top.region
                        LiveCountryScreen(
                            region = region,
                            invalidations = remember { LiveCatalog.invalidations },
                            load = { repo.countryChannels(region) },
                            onPlay = recordingPlayer(playChannel),
                            onBack = back,
                            previewUrl = channelPreviewUrl,
                        )
                    }
                    is Screen.LiveSection -> key(stateKey(top)) {
                        LiveSectionScreen(
                            type = top.type,
                            vm = liveSectionViewModel(
                                top.type,
                                remember { LiveCatalog.invalidations },
                            ),
                            onPlay = recordingPlayer(playChannel),
                            onBack = back,
                            previewUrl = channelPreviewUrl,
                        )
                    }
                    // Keyed: a resume link can replace one player with another, and the view
                    // is bound to its player only when it is made.
                    is Screen.Player -> key(top.url, top.request) {
                        PlayerScreen(
                            top.url,
                            top.label,
                            top.resume,
                            resumeStore,
                            subtitleCache,
                            onExit = back,
                            live = top.live,
                            sources = top.sources,
                            extrasLoader = top.extrasLoader,
                            onPlayNext = { next ->
                                // No sources, so the new player looks up its own copies and
                                // next episode.
                                nav.navigator.replaceTop(
                                    Screen.Player(
                                        next.url,
                                        next.label,
                                        next.resume,
                                        sources = emptyList(),
                                        extrasLoader = extrasLoaderFor(next.resume, emptyList()),
                                    ),
                                )
                            },
                        )
                    }
                }
            }
            if (refreshState == RefreshState.Refreshing && hasTopMenu(top)) {
                RefreshToastView(
                    RefreshToast("Refreshing…", Tokens.Text),
                    Modifier.align(Alignment.TopStart).padding(start = Tokens.SafeH, top = Tokens.SafeV),
                )
            }
            savedNotice?.let { notice ->
                LaunchedEffect(notice) {
                    delay(REFRESH_TOAST_MS)
                    savedNotice = null
                }
                RefreshToastView(
                    RefreshToast(notice, Tokens.Text),
                    Modifier.align(Alignment.BottomCenter).padding(bottom = Tokens.SafeV),
                )
            }
            // Just under the Settings gear.
            val corner =
                Modifier.align(Alignment.TopEnd).padding(end = Tokens.SafeH, top = NavHeight)
            RefreshResult(corner)
            GateResult(corner)
        }
    }

    /** A saved title has no copies with it, so they are looked up in the catalog as it is now. */
    private fun openSaved(summary: TitleSummary) {
        // A second OK while the catalog is still being indexed must not open the page twice.
        if (openingSaved?.isActive == true) return
        // The lookup can take a while until the index is loaded, so say the OK was heard.
        if (!catalogIndex.isReady()) savedNotice = "Preparing your library…"
        openingSaved = lifecycleScope.launch {
            val index = catalogIndex
            val sources = withContext(Dispatchers.IO) { orNull { index.matcher().match(summary) } }
            // The user moved on while this was looking.
            if (nav.navigator.stack.value.last() != Screen.Home) return@launch
            when {
                sources == null -> savedNotice = "Couldn't open it. Try again."
                sources.isEmpty() -> savedNotice = "Not available on this provider"
                else -> nav.navigator.push(Screen.Title(PlayableTitle(summary, sources)))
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
                cache = browseCache,
                stream = services::categoryHomeStream,
                refreshHome = services::refresh,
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

    /** Every Live TV page plays through this, so what it plays is recorded as recently watched. */
    @Composable
    private fun recordingPlayer(start: (Channel) -> Unit): (Channel) -> Unit {
        val vm = liveViewModel()
        return { ch -> vm.play(ch, start) }
    }

    @Composable
    private fun liveViewModel(): LiveViewModel =
        viewModel(key = regionKey(stateKey(Screen.Live))) {
            // Locals: the view model outlives the activity.
            val repo = liveRepo
            val favorites = favoritesStore
            val recents = recentsStore
            val client = xtream
            val resolver = applicationContext.contentResolver
            LiveViewModel(
                load = { LiveHome(repo.contentSections(), repo.regions()) },
                refreshHome = {
                    val (sections, countries) = repo.refreshLanding()
                    LiveHome(sections, countries)
                },
                isCached = repo::hasCache,
                invalidationMark = repo::invalidationMark,
                invalidate = repo::invalidateChannels,
                adultCategories = repo::adultCategoryIds,
                reduceMotion = {
                    Settings.Global.getFloat(
                        resolver,
                        Settings.Global.ANIMATOR_DURATION_SCALE,
                        1f,
                    ) == 0f
                },
                nowPlayingOf = repo::nowPlaying,
                backdropOf = repo::backdropFor,
                loadFavorites = { favorites.all() },
                loadRecents = { recents.all() },
                toggleFavorite = { favorites.toggle(it) },
                isFavorite = { favorites.has(it) },
                recordRecent = { recents.record(it) },
                isSecretUrl = client::isSecretUrl,
            )
        }

    @Composable
    private fun liveSearchViewModel(): LiveSearchViewModel =
        viewModel(key = regionKey("search-live")) {
            val repo = liveRepo
            LiveSearchViewModel(index = repo::searchIndex, regions = ::chosenLiveRegions)
        }

    @Composable
    private fun countriesViewModel(invalidations: Int): LiveLoadViewModel<List<Region>> =
        viewModel(key = freshKey(stateKey(Screen.LiveCountries), invalidations)) {
            val repo = liveRepo
            LiveLoadViewModel(repo::regions)
        }

    @Composable
    private fun liveSectionViewModel(type: String, invalidations: Int): LiveGridViewModel =
        viewModel(key = freshKey(regionKey(stateKey(Screen.LiveSection(type))), invalidations)) {
            LiveGridViewModel(page = liveRepo.sectionPager(type, LIVE_PAGE_SIZE))
        }

    @Composable
    private fun genreViewModel(kind: Kind, genreId: Int): GenreViewModel =
        // The name is only the heading, so it is no part of the key.
        viewModel(key = stateKey(Screen.Genre(kind, genreId, name = ""))) {
            GenreViewModel(kind, genreId, page = services::genrePage)
        }

    @Composable
    private fun searchViewModel(kind: Kind): SearchViewModel =
        viewModel(key = "search-$kind") {
            SearchViewModel(kind, search = services::search, recents = recentSearchStore)
        }
}

/**
 * The copies of the movie or episode [item] is of, and for an episode the one after it. Neither if
 * it is not in the catalog or the lookup fails: there is then just nothing more to offer.
 */
private suspend fun playbackExtrasFor(
    item: ResumeItem,
    index: CatalogIndex,
    xtream: XtreamClient,
): PlaybackExtras = withContext(Dispatchers.IO) {
    orNull {
        when (item.kind) {
            ResumeKind.MOVIE -> PlaybackExtras(
                movieSourcesFrom(index.matcher().copies(Kind.MOVIE, item.tmdbId), xtream::movieUrl),
                null,
            )
            ResumeKind.EPISODE -> {
                val season = item.season
                val episode = item.episode
                if (season == null || episode == null) {
                    null
                } else {
                    // One at a time, and one that fails is only left out.
                    val copies = byPreferredLanguage(index.matcher().copies(Kind.SERIES, item.tmdbId))
                        .take(MAX_SOURCES_TRIED)
                        .mapNotNull { copy ->
                            orNull { xtream.seriesEpisodes(copy.id) }?.let { copy to it }
                        }
                    PlaybackExtras(
                        episodeSourcesFrom(copies, season, episode, xtream::episodeUrl),
                        nextEpisodeFrom(item, copies, xtream::episodeUrl),
                    )
                }
            }
        }
    } ?: PlaybackExtras(emptyList(), null)
}

private inline fun <T> orNull(block: () -> T): T? =
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // The class only: request URLs carry the provider password.
        Log.w("Sources", "Lookup failed: ${e::class.simpleName}")
        null
    }

private fun stateKey(screen: Screen): String = when (screen) {
    Screen.Home -> "home"
    is Screen.Title -> "title-${screen.title.summary.kind}-${screen.title.summary.tmdbId}"
    is Screen.Category -> "category-${screen.kind}"
    is Screen.Genre -> "genre-${screen.kind}-${screen.genreId}"
    Screen.Settings -> "settings"
    Screen.Setup -> "setup"
    Screen.Live -> "live"
    Screen.LiveCountries -> "live-countries"
    is Screen.LiveContinent -> "live-continent-${screen.continent}"
    is Screen.LiveCountry -> "live-country-${screen.region}"
    is Screen.LiveSection -> "live-section-${screen.type}"
    is Screen.Player -> "player"
}

/** The screens with the nav across the top, which have room beside it. */
private fun hasTopMenu(screen: Screen): Boolean = when (screen) {
    Screen.Home, Screen.Settings, Screen.Live,
    is Screen.Category, is Screen.Genre,
    -> true
    Screen.Setup, Screen.LiveCountries,
    is Screen.LiveContinent, is Screen.LiveCountry, is Screen.LiveSection,
    is Screen.Title, is Screen.Player,
    -> false
}

private fun chosenLiveRegions(): List<String> =
    Config.current().liveRegions.ifEmpty { DEFAULT_LIVE_REGIONS }

/**
 * For a view model whose content depends on the chosen live regions: another choice gets a fresh one,
 * with nothing else rebuilt.
 */
private fun regionKey(base: String): String = "$base#${regionsSignature(Config.current())}"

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
