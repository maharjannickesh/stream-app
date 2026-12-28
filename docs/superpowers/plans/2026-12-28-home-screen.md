# Home Screen Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A new Android TV app whose home screen shows a trending slideshow, a Most Popular row with a 3-second preview panel, and a full-screen title page, all fed by TMDB and the owner's Xtream provider.

**Architecture:** Single-activity Kotlin app in Jetpack Compose. A data layer (TMDB client, Xtream client, catalog matcher) feeds a `HomeRepository`; home behaviour (slide advance, 3-second dwell, panel open/close) lives in a pure, unit-tested state reducer that the Compose UI renders. Screens are swapped by a small in-memory navigator, no navigation library.

**Tech Stack:** Kotlin 2.2.10, AGP 8.13.0, Compose BOM 2025.08.00, OkHttp 4.12.0, kotlinx.serialization 1.9.0, coroutines 1.10.2, Coil 2.7.0 (images), Media3 1.4.1 (player), JUnit 4.13.2, OkHttp MockWebServer. Versions mirror `~/ClaudeProjects/tvlauncher/gradle/libs.versions.toml`; copy, never cross-import.

**Spec:** `docs/design/2026-12-28-home-screen-brief.md`

## Global Constraints

- Project root `~/ClaudeProjects/stream-app`; application id `com.nickesh.streamapp` (placeholder name, owner has not named the app).
- minSdk 28, targetSdk 35, landscape only, `LEANBACK_LAUNCHER` intent filter, `android.software.leanback` required=false, touchscreen required=false.
- Build with `JAVA_HOME` = JDK 21 (system Java is 27 and breaks Gradle).
- Secrets live in gitignored `secrets.properties` (`TMDB_KEY`, `XTREAM_HOST`, `XTREAM_USER`, `XTREAM_PASS`) and reach code through `BuildConfig`. Never hardcode, log, or commit them. Never reuse keys found in the StreamEverything APK.
- No telemetry, no analytics, no location lookups.
- Stage named files in every commit; never `git add -A` or `git add <dir>`.
- Design tokens (exact, from the brief): background `#0B0D12`, surface `#151922`, text `#F2F4F8`, secondary text `#9AA3B2`, accent `#FFB020`, AI accent `#8B7CFF`; safe area 96dp left/right, 54dp top/bottom; focus = 1.08x scale + 4dp accent border, 150ms ease-out; panel transition 350ms; poster 220x330dp, 12dp corners; cast photo 96dp circle; no text below 20sp; slide title 64sp bold, row label 28sp, body 24sp.
- Timings (exact): slideshow auto-advance 8000ms; thumbnail dwell 3000ms; slideshow max 6 slides.
- Unit tests cover pure logic only. Every UI task ends with a screenshot from the emulator or TV as proof; a green unit test does not prove UI wiring.

## Review Focus

1. **TMDB or provider unreachable at launch:** home shows a readable error with a Retry button that has focus; never a blank screen or crash. (Task 4 test, Task 6 screenshot.)
2. **Fewer than 6 playable trending titles, including zero:** slideshow shows what exists with a matching dot count; with zero the slideshow is hidden and focus starts on the Most Popular row. (Task 4 and Task 5 tests.)
3. **Fast D-pad travel along the row:** the dwell timer never opens the panel for a thumbnail that is no longer focused. (Task 5 test.)
4. **Missing artwork or text:** null backdrop, poster, logo, description or cast renders a neutral placeholder and "No description available."; nothing collapses or crashes. (Task 2 test for parsing nulls, Task 6 and 7 screenshots.)
5. **Very large provider catalog (tens of MB of JSON) and series with no seasons or episodes:** the list is parsed as a stream without holding the whole body in memory; a series with no episodes shows "No episodes available" and no Play button. (Task 3 tests, Task 7 screenshot.)

---

### Task 1: Project scaffold that boots to an empty themed screen

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, Gradle wrapper (copy from tvlauncher), `.gitignore`, `secrets.properties.example`
- Create: `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `app/src/main/res/drawable/banner.xml` (320x180 placeholder), `app/src/main/res/values/strings.xml`
- Create: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt`, `.../ui/theme/Tokens.kt`
- Create: `tools/tv.sh` (copy of tvlauncher's, package name changed, host from `TV_HOST` env, default `10.0.0.3`)

**Interfaces:**
- Produces: `object Tokens` with `Background`, `Surface`, `Text`, `TextSecondary`, `Accent`, `AiAccent` (`Color`), `SafeH = 96.dp`, `SafeV = 54.dp`, `FocusScale = 1.08f`, `FocusBorder = 4.dp`, `FocusMs = 150`, `PanelMs = 350`, `PosterW = 220.dp`, `PosterH = 330.dp`.
- Produces: `BuildConfig.TMDB_KEY`, `XTREAM_HOST`, `XTREAM_USER`, `XTREAM_PASS` (String; empty when `secrets.properties` is absent so the build never fails).

- [ ] **Step 1:** `git init` in the project root; write `.gitignore` covering `secrets.properties`, `local.properties`, `build/`, `.gradle/`, `*.keystore`, `*.pem`.
- [ ] **Step 2:** Create the Gradle files with the versions in Tech Stack, plus `coil-compose`, `media3-exoplayer`, `media3-exoplayer-hls`, `media3-ui`, `mockwebserver`. `app/build.gradle.kts` reads `secrets.properties` into `buildConfigField`s.
- [ ] **Step 3:** Manifest per Global Constraints; `INTERNET` and `RECORD_AUDIO` permissions; `usesCleartextTraffic="true"` (providers often serve plain http).
- [ ] **Step 4:** `MainActivity` sets a Compose surface filled with `Tokens.Background`.
- [ ] **Step 5:** Run `JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:assembleDebug`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 6:** Install on the `Pixel_Bara`-style TV emulator or the TV and screenshot. Expected: solid `#0B0D12` screen; app appears in the TV launcher.
- [ ] **Step 7:** Commit named files: "chore: scaffold stream-app".

### Task 2: TMDB client

**Files:**
- Create: `app/src/main/java/com/nickesh/streamapp/data/Models.kt`, `.../data/TmdbClient.kt`
- Test: `app/src/test/java/com/nickesh/streamapp/data/TmdbClientTest.kt`, fixtures under `app/src/test/resources/tmdb/`

**Interfaces:**
- Produces:
```kotlin
enum class Kind { MOVIE, SERIES }
data class TitleSummary(val tmdbId: Int, val kind: Kind, val title: String, val year: String?,
    val overview: String?, val rating: Double?, val genres: List<String>,
    val posterUrl: String?, val backdropUrl: String?)
data class CastMember(val name: String, val character: String?, val photoUrl: String?)
data class TitleDetails(val summary: TitleSummary, val runtimeMin: Int?, val seasonCount: Int?,
    val logoUrl: String?, val trailerYoutubeKey: String?, val cast: List<CastMember>)
data class EpisodeMeta(val number: Int, val name: String, val overview: String?,
    val runtimeMin: Int?, val stillUrl: String?)
class TmdbClient(http: OkHttpClient, apiKey: String, baseUrl: String = "https://api.themoviedb.org/3/") {
    suspend fun trendingToday(): List<TitleSummary>          // trending/all/day, movies + tv only
    suspend fun popular(): List<TitleSummary>                // movie/popular + tv/popular, interleaved
    suspend fun details(tmdbId: Int, kind: Kind): TitleDetails  // append_to_response=credits,videos,images
    suspend fun season(tmdbId: Int, season: Int): List<EpisodeMeta>
}
```
- Image URLs: poster `https://image.tmdb.org/t/p/w342`, backdrop `w1280`, still `w300`, profile `w185`, logo `w500`. Genre ids map to names through a constant table in `TmdbClient.kt`.

- [ ] **Step 1: Write failing tests** (MockWebServer, fixture JSON):
  - `trendingToday_dropsPeople_andMapsFields`: fixture with one movie, one tv, one person → size 2; first is `Kind.MOVIE`, `year == "2024"`, `posterUrl` ends with the fixture's poster path.
  - `nullArtwork_andEmptyOverview_parseToNulls`: item with `poster_path: null`, `backdrop_path: null`, `overview: ""` → `posterUrl == null`, `backdropUrl == null`, `overview == null`.
  - `details_picksYoutubeTrailer_andCapsCastAt12`: videos containing a Vimeo trailer, a YouTube teaser and a YouTube trailer → key of the YouTube trailer; 20 cast in → 12 out.
  - `httpError_throwsIOException`: 500 → `IOException`.
- [ ] **Step 2:** Run `./gradlew :app:testDebugUnitTest --tests '*TmdbClientTest'`. Expected: FAIL, unresolved `TmdbClient`.
- [ ] **Step 3:** Implement `Models.kt` and `TmdbClient.kt` with kotlinx.serialization (`ignoreUnknownKeys = true`), calls on `Dispatchers.IO`.
- [ ] **Step 4:** Re-run. Expected: PASS.
- [ ] **Step 5:** Commit: "feat: TMDB client".

### Task 3: Xtream client and provider catalog

**Files:**
- Create: `.../data/XtreamClient.kt`, `.../data/ProviderCatalog.kt`, `.../data/NameTags.kt`
- Test: `.../data/XtreamClientTest.kt`, `.../data/NameTagsTest.kt`, fixtures under `app/src/test/resources/xtream/`

**Interfaces:**
- Produces:
```kotlin
data class ProviderEntry(val id: Int, val kind: Kind, val rawName: String, val tmdbId: Int?,
    val year: String?, val container: String?, val quality: String?, val language: String?)
data class ProviderEpisode(val id: Int, val season: Int, val number: Int, val title: String, val container: String)
class XtreamClient(http: OkHttpClient, host: String, user: String, pass: String) {
    suspend fun vodStreams(): List<ProviderEntry>     // action=get_vod_streams, streamed parse
    suspend fun seriesList(): List<ProviderEntry>     // action=get_series
    suspend fun seriesEpisodes(seriesId: Int): Map<Int, List<ProviderEpisode>>  // get_series_info, keyed by season
    fun movieUrl(entry: ProviderEntry): String        // {host}/movie/{user}/{pass}/{id}.{container}
    fun episodeUrl(ep: ProviderEpisode): String       // {host}/series/{user}/{pass}/{id}.{container}
}
object NameTags { fun quality(rawName: String): String?; fun language(rawName: String): String?; fun cleanTitle(rawName: String): String }
class ProviderCatalog(client: XtreamClient, cacheDir: File, now: () -> Long = System::currentTimeMillis) {
    suspend fun entries(): List<ProviderEntry>        // disk cache, refreshed when older than 24h
}
```
- `NameTags.quality` returns one of `"4K"`, `"1080p"`, `"720p"`, `"SD"` or null from tokens `4K|UHD|2160`, `FHD|1080`, `HD|720`, `SD|480`. `language` returns the upper-cased 2-letter prefix of names shaped `XX - Title` or `XX| Title`, else null. `cleanTitle` strips that prefix, quality tokens and a trailing `(YYYY)`.

- [ ] **Step 1: Write failing tests:**
  - `vodStreams_mapsTmdbIdAndContainer`: fixture row `{"stream_id":7,"name":"EN - Dune (2021) 4K","tmdb":"438631","container_extension":"mkv"}` → `id == 7`, `tmdbId == 438631`, `quality == "4K"`, `language == "EN"`, `year == "2021"`.
  - `blankOrMissingTmdb_isNull`: `"tmdb":""` and absent key → `tmdbId == null`.
  - `largeList_parsesAsStream`: a generated 50,000-row response parses to 50,000 entries (use `Json.decodeToSequence` on the response stream; assert the client never calls `body.string()` by serving through a source that fails on full buffering, or cap test heap with `maxHeapSize = "256m"`).
  - `seriesEpisodes_emptyOrArrayShapedEpisodes_returnsEmptyMap`: `"episodes": []` and missing `episodes` → empty map, no exception.
  - `movieUrl_format`: host `http://h:80`, user `u`, pass `p`, id 7, `mkv` → `http://h:80/movie/u/p/7.mkv`.
  - `catalog_usesCacheWithin24h_andRefetchesAfter`: second `entries()` at +1h makes no request; at +25h makes one.
  - `NameTagsTest`: `"EN - Dune (2021) 4K"` → quality `4K`, language `EN`, cleanTitle `Dune`; `"Dune"` → nulls, cleanTitle `Dune`.
- [ ] **Step 2:** Run `--tests '*Xtream*' --tests '*NameTags*'`. Expected: FAIL.
- [ ] **Step 3:** Implement the three files. Never put the password in a log line or exception message.
- [ ] **Step 4:** Re-run. Expected: PASS.
- [ ] **Step 5:** Commit: "feat: Xtream client and provider catalog".

### Task 4: Catalog matching and HomeRepository

**Files:**
- Create: `.../data/CatalogMatcher.kt`, `.../data/HomeRepository.kt`
- Test: `.../data/CatalogMatcherTest.kt`, `.../data/HomeRepositoryTest.kt`

**Interfaces:**
- Consumes: `TmdbClient`, `ProviderCatalog`, `ProviderEntry`, `TitleSummary`, `NameTags` (Tasks 2, 3).
- Produces:
```kotlin
data class PlayableTitle(val summary: TitleSummary, val sources: List<ProviderEntry>)  // best source first
class CatalogMatcher(entries: List<ProviderEntry>) { fun match(t: TitleSummary): List<ProviderEntry> }
data class HomeContent(val slides: List<PlayableTitle>, val popular: List<PlayableTitle>)
sealed interface HomeLoad { object Loading : HomeLoad; data class Ready(val content: HomeContent) : HomeLoad; data class Failed(val message: String) : HomeLoad }
class HomeRepository(tmdb: TmdbClient, catalog: ProviderCatalog) { suspend fun load(): HomeLoad }
```
- Matching rule: same `kind` and equal `tmdbId` when the entry has one; otherwise equal normalized title (lower-case, alphanumerics only, from `NameTags.cleanTitle`) and, when both sides have a year, equal year. Sort sources by quality `4K > 1080p > 720p > SD > null`.

- [ ] **Step 1: Write failing tests:**
  - `match_byTmdbId_ignoresNameDifferences`; `match_byTitleAndYear_whenNoTmdbId`; `match_sameTitleDifferentYear_isNoMatch`; `match_movieNeverMatchesSeries`; `match_sortsBestQualityFirst`.
  - `load_keepsOnlyPlayable_andCapsSlidesAt6`: 10 trending of which 8 match → `slides.size == 6`.
  - `load_fewerThanSix_keepsWhatMatches`: 2 match → `slides.size == 2`; 0 match → `slides.isEmpty()` and still `Ready`.
  - `load_popularExcludesNothingInSlides_butHasNoDuplicatesWithinItself`.
  - `load_tmdbFailure_returnsFailedWithMessage`: TMDB throws `IOException` → `Failed("Can't reach the movie database. Check the connection and try again.")`; provider failure → `Failed("Can't reach your TV provider. Check the connection and try again.")`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement. `CatalogMatcher` indexes entries by `(kind, tmdbId)` and by `(kind, normalizedTitle)` once in its constructor.
- [ ] **Step 4:** Re-run. Expected: PASS.
- [ ] **Step 5:** Commit: "feat: catalog matching and home repository".

### Task 5: Home behaviour reducer

**Files:**
- Create: `.../home/HomeState.kt`
- Test: `.../home/HomeStateTest.kt`

**Interfaces:**
- Produces:
```kotlin
enum class Zone { MENU, SLIDESHOW, ROW }
data class HomeState(val slideCount: Int, val popularCount: Int, val zone: Zone, val slide: Int = 0,
    val thumb: Int = 0, val thumbFocusedAtMs: Long? = null, val panelOpen: Boolean = false,
    val lastAdvanceMs: Long = 0)
sealed interface HomeEvent {
    data class Tick(val nowMs: Long) : HomeEvent
    data class Focus(val zone: Zone, val thumb: Int = 0, val nowMs: Long) : HomeEvent
    data class SlideStep(val delta: Int, val nowMs: Long) : HomeEvent
    object ClosePanel : HomeEvent
}
const val DWELL_MS = 3000L; const val ADVANCE_MS = 8000L
fun initialHomeState(slideCount: Int, popularCount: Int, nowMs: Long): HomeState
fun reduce(s: HomeState, e: HomeEvent): HomeState
val HomeState.dwellProgress: (nowMs: Long) -> Float   // 0f..1f for the progress ring
```

- [ ] **Step 1: Write failing tests:**
  - `initial_focusOnSlideshow`; `initial_noSlides_focusOnRow`.
  - `tick_advancesSlideAfter8000ms_andWraps`; `tick_at7999_doesNotAdvance`.
  - `slideStep_resetsAdvanceTimer_andWraps`.
  - `dwell_opensPanelAt3000ms`; `dwell_at2999_staysClosed`.
  - `movingThumbBefore3000_restartsTimer`: focus thumb 0 at t=0, thumb 1 at t=2500, Tick 3100 → closed; Tick 5500 → open with `thumb == 1`.
  - `fastTravel_neverOpensForStaleThumb`: focus thumbs 0..5 at 200ms intervals then Tick at 3100 → closed.
  - `panelOpen_movingThumb_staysOpenImmediately`.
  - `panelOpen_pausesAutoAdvance`: Tick +20000 with panel open → `slide` unchanged.
  - `closePanel_returnsToRowClosed_andRestartsDwell`; `focusLeavingRow_closesPanel_andClearsDwell`.
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement as pure functions, no Android imports.
- [ ] **Step 4:** Re-run. Expected: PASS.
- [ ] **Step 5:** Commit: "feat: home behaviour reducer".

### Task 6: Home screen UI

**Files:**
- Create: `.../home/HomeScreen.kt`, `.../home/TopMenu.kt`, `.../home/Slideshow.kt`, `.../home/PopularRow.kt`, `.../home/PreviewPanel.kt`, `.../home/HomeViewModel.kt`, `.../ui/Focusable.kt`, `.../ui/Placeholder.kt`
- Modify: `MainActivity.kt`

**Interfaces:**
- Consumes: `HomeRepository.load()`, `HomeLoad`, `HomeContent`, `PlayableTitle`, `reduce`, `HomeState`, `Tokens`.
- Produces: `@Composable fun HomeScreen(vm: HomeViewModel, onOpenTitle: (PlayableTitle) -> Unit, onPlay: (PlayableTitle) -> Unit, onMenu: (MenuItem) -> Unit)`; `enum class MenuItem { HOME, SERVICES, LIVE_TV, SEARCH, AI, SETTINGS }`; `fun Modifier.tvFocusable(onClick: () -> Unit): Modifier` (applies the Global Constraints focus style); `HomeViewModel` exposes `load: StateFlow<HomeLoad>`, `state: StateFlow<HomeState>`, `fun send(e: HomeEvent)`, `fun retry()`, and drives a 250ms `Tick`.

Layout facts the implementer must honour (brief, states 1 and 2):
- Menu: Home, Services, Live TV, Search grouped and horizontally centred; AI (violet, sparkle icon) then Settings (gear) right-aligned; no solid bar, a top-to-transparent dark gradient; Home marked as current.
- Slideshow fills the top 2/3: backdrop full-bleed with left dark gradient, label "TRENDING TODAY", title (logo image when available), facts line, 2-line description, buttons Play and More info, dots bottom right; crossfade between slides.
- Row label "Most Popular"; posters with the progress ring driven by `dwellProgress` on the focused one.
- When `panelOpen`: slideshow animates up and out in 350ms, row moves to top, preview panel fills below with dimmed backdrop, title, facts line (year, genre, rating, quality, language, season count), description up to 5 lines, cast circles, hint "Press OK for more". Panel has no focusable children.
- Keys: per the brief's remote table. OK on a thumbnail calls `onOpenTitle`; Up or Back on the row with panel open sends `ClosePanel`; Back on home with panel closed is not consumed.
- `Failed` state: centred message plus a focused "Retry" button. `Loading`: skeleton blocks, no spinner text below 20sp.
- Preview panel needs `TitleDetails` for cast; fetch lazily through the view model when the panel opens and show the panel immediately with what `TitleSummary` already has.

- [ ] **Step 1:** Build the composables against a hard-coded `HomeContent` preview fixture; wire `MainActivity` to `HomeScreen`.
- [ ] **Step 2:** Wire the real `HomeRepository` (constructed in `MainActivity` from `BuildConfig`).
- [ ] **Step 3:** Run all unit tests and `assembleDebug`. Expected: PASS, BUILD SUCCESSFUL.
- [ ] **Step 4:** On device, capture and inspect screenshots: (a) home at launch with focus on Play, (b) focus on a thumbnail at ~1.5s showing a partial ring, (c) preview panel open, (d) after Right with the panel open showing a different title, (e) after Back showing the slideshow again, (f) airplane-mode launch showing the error and Retry. Confirm focus before each key press.
- [ ] **Step 5:** Commit: "feat: home screen with slideshow, popular row and preview panel".

### Task 7: Full-screen title page

**Files:**
- Create: `.../title/TitleScreen.kt`, `.../title/TitleViewModel.kt`, `.../title/EpisodeRow.kt`, `.../title/TitleLogic.kt`, `.../nav/Navigator.kt`
- Test: `.../title/TitleLogicTest.kt`
- Modify: `MainActivity.kt`

**Interfaces:**
- Consumes: `PlayableTitle`, `TmdbClient.details/season`, `XtreamClient.seriesEpisodes/movieUrl/episodeUrl`, `tvFocusable`.
- Produces:
```kotlin
sealed interface Screen { object Home : Screen; data class Title(val title: PlayableTitle) : Screen
    data class Placeholder(val item: MenuItem) : Screen; data class Player(val url: String, val label: String) : Screen }
class Navigator { val stack: StateFlow<List<Screen>>; fun push(s: Screen); fun pop(): Boolean }
data class EpisodeItem(val provider: ProviderEpisode, val meta: EpisodeMeta?)
object TitleLogic {
    fun mergeEpisodes(provider: List<ProviderEpisode>, meta: List<EpisodeMeta>): List<EpisodeItem>  // provider is the source of truth
    fun factsLine(d: TitleDetails, best: ProviderEntry?): String   // "2024 · 2h 08m · Action · ★ 7.6 · 4K · EN"
    fun runtimeText(min: Int?): String?                            // 128 -> "2h 08m", 52 -> "52m", null -> null
}
@Composable fun TitleScreen(vm: TitleViewModel, onPlay: (url: String, label: String) -> Unit, onTrailer: (youtubeKey: String) -> Unit)
```

Layout facts (brief, state 3): full-screen backdrop with left gradient; title, facts line, description; buttons Play and Trailer (Trailer hidden when there is no key); movie adds "Other sources" chips when `sources.size > 1`, each playing that copy; series adds season tabs, a horizontal episode row of landscape stills with number, name, length, and the focused episode's one-line summary beneath, and Play targets season 1 episode 1 labelled "Play S1 E1"; cast row; vertical scroll with a fixed, dimming backdrop; focus starts on Play; Back pops to home, which must restore focus to the same thumbnail and panel state (home state lives in the retained `HomeViewModel`). Series with no provider episodes: "No episodes available", no Play button. Resume, "Play from start" and watched progress need a watch history that does not exist yet; leave them out.

- [ ] **Step 1: Write failing tests:** `mergeEpisodes_keepsProviderEpisodesWithoutMeta`; `mergeEpisodes_dropsMetaWithoutProviderEpisode`; `runtimeText_formats` (128 → `2h 08m`, 52 → `52m`, null → null); `factsLine_skipsMissingParts` (no runtime, no rating → no dangling separators).
- [ ] **Step 2:** Run. Expected: FAIL.
- [ ] **Step 3:** Implement `TitleLogic`, then `Navigator`, view model and screen; `MainActivity` renders the top of the stack and routes Back to `Navigator.pop()`. `onOpenTitle` and the slideshow's More info push `Screen.Title`.
- [ ] **Step 4:** Unit tests and `assembleDebug`. Expected: PASS.
- [ ] **Step 5:** Device screenshots: movie page, series page with a season other than 1 selected and an episode focused, page scrolled to cast, Back landing on the same thumbnail. Confirm focus before each key press.
- [ ] **Step 6:** Commit: "feat: full-screen title page".

### Task 8: Play, Trailer and menu destinations

**Files:**
- Create: `.../player/PlayerScreen.kt`, `.../ui/PlaceholderScreen.kt`
- Modify: `MainActivity.kt`

**Interfaces:**
- Consumes: `Screen.Player`, `Screen.Placeholder`, `Navigator`, `XtreamClient.movieUrl/episodeUrl`.
- Produces: `@Composable fun PlayerScreen(url: String, label: String, onExit: () -> Unit)`; `@Composable fun PlaceholderScreen(item: MenuItem)`.

- [ ] **Step 1:** `PlayerScreen`: Media3 `ExoPlayer` in a `PlayerView` with its default controls, released on dispose, keeps the screen on, Back exits. This is a minimal stand-in; the real player is a later design.
- [ ] **Step 2:** Slideshow Play plays a movie's best source or, for a series, opens its title page. Title page Play and episode OK push `Screen.Player`.
- [ ] **Step 3:** Trailer: `Intent(ACTION_VIEW, "https://www.youtube.com/watch?v=<key>")`; if nothing handles it, show "No app available to play the trailer."
- [ ] **Step 4:** Menu: Services, Live TV, Search, AI and Settings each push `Screen.Placeholder` showing the section name and "Coming soon"; Back returns to home with focus on that menu item.
- [ ] **Step 5:** Device proof: a movie plays with picture and sound for 30 seconds; an episode plays; Trailer opens YouTube; each menu item opens its placeholder and returns. Screenshot each.
- [ ] **Step 6:** Commit: "feat: playback, trailer and menu placeholders".
