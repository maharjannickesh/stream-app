# Movies, Series & Per-Section Search Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Turn the single "Services" placeholder into two browse sections — **Movies** and **Series** — each a category-filtered hero slideshow over genre rails, with a per-section Search opened from a chip under the active nav pill.

**Architecture:** Reuse the app's existing pattern — TMDB supplies "what's popular" (trending, popular-by-genre, search), and `CatalogMatcher` narrows each TMDB list to the titles the provider can actually play (`PlayableTitle`). A new `ServicesRepository` wraps `TmdbClient` + the shared `ProviderCatalog` and exposes hero/rails/genre-page/search queries. The hero reuses `home/Slideshow.kt`; a new `PosterRail` renders each genre row; a lazy grid backs "See all". Nav gains Movies/Series sections and a contextual Search screen. Live TV and AI stay placeholders.

**Tech Stack:** Kotlin 2.2.10, JDK 21, Jetpack Compose for TV, Media3, Coil, kotlinx.serialization, coroutines, OkHttp. JUnit4 + kotlinx-coroutines-test. Build: `caffeinate -dimsu env JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest :app:assembleDebug`.

**Spec:** the approved HTML mockup `/private/tmp/claude-502/s/913860394726/scratchpad/mockup-services.html` (Movies hero + genre rails; See-all grid; per-section Search chip under the active pill) plus the design notes in this header.

## Global Constraints

- **Secret-safety (unchanged, binding):** never log/print/commit the Xtream password, any API key, or any provider/stream URL. New data code throws no exception that carries a URL, body or parser message (see the `XtreamClient` / `TmdbClient` / `HomeRepository` class comments — follow them). No analytics/telemetry/location.
- **Weak device:** NO live backdrop blur anywhere — faux-glass only (`Modifier.glass`). No amber `0xFFFFB020`. Use `ui/theme/Tokens.kt` + `Modifier.glass`/`ringedPill`; introduce no one-off colors.
- **Font:** Outfit is inherited app-wide via `LocalTextStyle` — never set a font family on a `Text`.
- **Design canvas:** 1 dp = 1 px of the 1920×1080 design (`DesignCanvas`). Portrait poster size is `Tokens.CardW`×`Tokens.CardH` (reuse it).
- **Playable-only:** every title shown is a `PlayableTitle` (TMDB summary matched to ≥1 provider source). TMDB rows the provider can't play are dropped, exactly as `HomeRepository` does.
- **Only what the provider can play drives counts:** a genre/See-all/search shows matched titles, never raw TMDB totals. Never render a whole catalog at once — rails cap at a top slice, See-all and Search page lazily.
- **Stage only named files for git; NEVER `git add -A`/`git add <dir>`.** One or a few focused commits per task. Commit trailers:
  `Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>` then `Claude-Session: https://claude.ai/code/session_01QuJFAaJ6DKaQ2GxtrtgyLF`.

## Design decisions (rulings; adjust only if the user asks)

- **Genres from TMDB, matched to the provider.** For each section we query TMDB `discover` by genre id (sorted by popularity) and match to the catalog. Genre ids come from the existing `GENRES` map in `TmdbClient.kt`.
  - **Movies rails (in order):** Action (28), Comedy (35), Horror (27), Science Fiction (878), Thriller (53), Drama (18), Adventure (12), Animation (16), Family (10751), Romance (10749).
  - **Series rails (in order):** Action & Adventure (10759), Comedy (35), Drama (18), Sci-Fi & Fantasy (10765), Crime (80), Mystery (9648), Animation (16), Kids (10762), Reality (10764), Documentary (99).
- **Hero = category-filtered trending.** Movies hero = `trending/movie/day`; Series hero = `trending/tv/day`; matched to the catalog; up to 6 slides. Home keeps its mixed hero unchanged.
- **Rail size:** each rail shows up to **18** matched titles (pull a couple of TMDB pages until it has 18 or pages run out). Empty rails (no playable matches) are omitted.
- **Search v1 = on-screen/remote text entry** (Android TV soft keyboard via a focused text field). Phone-QR typing for search is explicitly **out of scope** for v1 (a later reuse of the companion server).
- **Search copy:** the chip and the search screen header read just **"Search"** (scope is implied by the active section).
- **Nav:** replace the single `Services` pill with **`Movies`** and **`Series`**; remove the top-level `Search` pill (search is now the per-section chip). `Live TV` and `AI` remain placeholder pills.

## Review Focus

- **Account rebuild wipes stale catalog** — the new `ServicesRepository` must read titles through the shared `ProviderCatalog`, so an account change (which deletes `provider_catalog.json` and rebuilds, see `MainActivity.rebuild`) is reflected. (Task 2 shares one `ProviderCatalog`; Task 3 hoists it.)
- **Empty / unconfigured / provider-rejected** — Movies/Series before the catalog loads show a loading state, not a crash; a provider/TMDB failure shows a retry message like Home (reuse `HomeLoad`-style states). (Tasks 2 & 4.)
- **A genre or a search with zero playable matches** — shows an empty-state message, never a blank focusable void that traps the D-pad. (Tasks 5 & 6.)
- **Query churn** — typing quickly must debounce and cancel the previous search; results never arrive out of order for a stale query. (Task 6.)
- **Paging past the end** — See-all / search stop requesting pages once TMDB reports the last page; no infinite loop, no duplicate rows. (Tasks 5 & 6, test with a 1-page and a multi-page fake.)

---

### Task 1: TMDB discover, search, and trending-by-kind

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/data/TmdbClient.kt`
- Test: `app/src/test/java/com/nickesh/streamapp/data/TmdbClientTest.kt` (create; use `okhttp3.mockwebserver.MockWebServer` — add `testImplementation` in `app/build.gradle.kts` + `gradle/libs.versions.toml` if absent; follow any existing MockWebServer use, else wire the dependency).

**Interfaces:**
- Produces:
  - `data class TitlePage(val titles: List<TitleSummary>, val page: Int, val totalPages: Int) { val hasMore: Boolean get() = page < totalPages }`
  - `suspend fun TmdbClient.trending(kind: Kind): List<TitleSummary>` — `trending/movie/day` or `trending/tv/day`, mapped like `trendingToday()` but single-kind.
  - `suspend fun TmdbClient.discover(kind: Kind, genreId: Int, page: Int = 1): TitlePage` — `discover/movie` / `discover/tv` with `with_genres=<id>`, `sort_by=popularity.desc`, `page=<page>`, `include_adult=false`.
  - `suspend fun TmdbClient.search(kind: Kind, query: String, page: Int = 1): TitlePage` — `search/movie` / `search/tv` with `query`, `page`, `include_adult=false`.
- Consumes: the private `get<T>` helper, `ItemDto`, `GENRES`, `summary(...)`. Extend `PageDto` with `@SerialName("total_pages") val totalPages: Int = 1` and `val page: Int = 1`.

**Steps:**
- [ ] **Step 1: Failing tests.** In `TmdbClientTest`, start a `MockWebServer`, construct `TmdbClient(http, "k", baseUrl = server.url("/").toString())`, and assert:
  - `discover(Kind.MOVIE, 27, 2)` requests a path containing `discover/movie` with query `with_genres=27`, `sort_by=popularity.desc`, `page=2`, and returns `TitlePage(titles mapped, page=2, totalPages=<from json>)`; `hasMore` true when `page<totalPages`.
  - `search(Kind.SERIES, "the con")` requests `search/tv` with `query=the+con` and maps results to `Kind.SERIES`.
  - `trending(Kind.MOVIE)` requests `trending/movie/day` and maps to `Kind.MOVIE`.
  - A non-2xx response throws `IOException` whose message contains the path but NOT the api key.
- [ ] **Step 2:** Run the tests; verify they fail to compile/much (methods absent).
- [ ] **Step 3:** Implement the three functions and `TitlePage`; extend `PageDto`. Keep the api key out of every thrown message (the existing `get` already does this).
- [ ] **Step 4:** Run tests; verify pass.
- [ ] **Step 5:** `git add` the two files (+ gradle files if a dep was added); commit.

---

### Task 2: ServicesRepository (hero, genre rails, genre page, search)

**Files:**
- Create: `app/src/main/java/com/nickesh/streamapp/data/ServicesRepository.kt`
- Test: `app/src/test/java/com/nickesh/streamapp/data/ServicesRepositoryTest.kt`

**Interfaces:**
- Consumes: `TmdbClient` (Task 1 additions), `ProviderCatalog.entries()`, `CatalogMatcher`, `PlayableTitle`, `TitleSummary`, `Kind`, `Rail` genre lists from this plan's rulings.
- Produces:
  - `data class GenreRail(val id: Int, val name: String, val titles: List<PlayableTitle>)`
  - `data class CategoryHome(val hero: List<PlayableTitle>, val rails: List<GenreRail>)`
  - `class ServicesRepository(private val tmdb: TmdbClient, private val catalog: ProviderCatalog, private val railsFor: (Kind) -> List<Pair<Int, String>> = ::defaultRails)` with:
    - `suspend fun categoryHome(kind: Kind): CategoryHome` — builds the matcher once from `catalog.entries()`; hero = `tmdb.trending(kind)` matched, take 6; each rail = pull `discover(kind, id, page)` pages (page 1, then 2 if needed) until ≥18 matched or `!hasMore`, take 18; drop empty rails. Dispatch the matcher work on `Dispatchers.Default` (entries are many), like `HomeRepository`.
    - `suspend fun genrePage(kind: Kind, genreId: Int, page: Int): Pair<List<PlayableTitle>, Boolean>` — one TMDB page matched to playable titles + `hasMore`.
    - `suspend fun search(kind: Kind, query: String, page: Int): Pair<List<PlayableTitle>, Boolean>` — blank query → `(emptyList(), false)`.
  - A `playable(List<TitleSummary>)` helper mirroring `HomeRepository.playable` (distinctBy kind+tmdbId, `match` non-empty → `PlayableTitle`).
  - Wrap TMDB/provider calls in the same `attempt {}` style as `HomeRepository` (swallow to a safe empty result; rethrow `CancellationException`; log class name only). `categoryHome` returning all-empty is the signal the screen shows its failure/empty state.

**Steps:**
- [ ] **Step 1: Failing tests** with a fake `TmdbClient` seam and a fake catalog. (To avoid real HTTP, extract the three TMDB calls behind a small `interface TitleSource { suspend fun trending(kind); suspend fun discover(kind,id,page); suspend fun search(kind,q,page) }` that `TmdbClient` satisfies via a thin adapter, OR inject lambdas. Prefer an interface the repo depends on; the real adapter lives in `MainActivity`.) Assert:
  - `categoryHome` drops a rail whose TMDB titles match nothing in the catalog, keeps one that matches, and caps hero at 6 / rails at 18.
  - `genrePage`/`search` return only playable matches and propagate `hasMore`.
  - blank `search` query → empty, no TMDB call.
- [ ] **Step 2:** Run; verify fail.
- [ ] **Step 3:** Implement `ServicesRepository` + `defaultRails(kind)` (the two genre lists from the rulings).
- [ ] **Step 4:** Run; pass.
- [ ] **Step 5:** `git add` the two files; commit.

---

### Task 3: Nav — Movies/Series sections, the contextual Search, and wiring

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/home/TopMenu.kt` (MenuItem; pills; the search chip)
- Modify: `app/src/main/java/com/nickesh/streamapp/nav/Navigator.kt` (new screens; `selectSection`; `sectionOf`)
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (hoist `ProviderCatalog`; dispatch new screens; build the new view models)
- Test: `app/src/test/java/com/nickesh/streamapp/nav/NavigatorTest.kt` (create or extend)

**Interfaces:**
- `enum class MenuItem { HOME, MOVIES, SERIES, LIVE_TV, AI, SETTINGS }` (SERVICES and SEARCH removed).
- New `Screen`s: `data class Section(val kind: Kind)` *or* `object Movies`/`object Series` (choose `data class Category(val kind: Kind)` to share one screen), `data class Genre(val kind: Kind, val genreId: Int, val name: String)`, `data class Search(val kind: Kind)`.
- `sectionOf`: `Screen.Category(MOVIE)→MOVIES`, `(SERIES)→SERIES`; `Genre`/`Search` return the owning section's `MenuItem` (so the nav shows Movies/Series active while inside them, and the chip stays under the right pill); `Title/Player/Settings/Setup` → null.
- `Navigator.selectSection(MenuItem)`: HOME→Home; MOVIES→`Category(MOVIE)`; SERIES→`Category(SERIES)`; LIVE_TV/AI→`Placeholder(item)`; SETTINGS→push Settings.
- `Navigator`: add `fun openSearch(kind: Kind) = push(Screen.Search(kind))` and `fun openGenre(kind, id, name) = push(Screen.Genre(...))`.
- `TopMenu`: render `Home · Movies · Series · Live TV` centered (+ AI/gear right). Add a `onSearch: () -> Unit` param and a **search chip** anchored directly under the active pill when the active section supports search (Movies/Series/Live TV): a glass `ringedPill` with the `SearchIcon` + "Search", reachable by D-pad Down from the active pill (and Up back to it); it sits in the scrim area under the pill row. When the section has no search (Home), no chip. Keep `onDown` (into page content) working — Down from the pill goes to the chip first, then the chip's Down goes to content.
- `MainActivity`: hoist `private val catalog by lazy { ProviderCatalog(xtream, applicationContext.cacheDir) }`; pass it to both `HomeRepository` and a new `ServicesRepository(tmdb, catalog)` (adapter wrapping `tmdb::trending/discover/search`). Add view models for Category/Genre/Search (Task 4–6) and dispatch the new screens in `Screens()`; extend `stateKey`.

**Steps:**
- [ ] **Step 1:** Tests for `Navigator`: `selectSection(MOVIES)` makes `Category(MOVIE)` the lone stack base; `openSearch(SERIES)` pushes `Search(SERIES)` and `sectionOf` of the top is `SERIES`; `openGenre` pushes and `sectionOf` stays the section; Back from a `Search`/`Genre` returns to the section; Back from a section → Home (existing behavior).
- [ ] **Step 2:** Run; fail.
- [ ] **Step 3:** Update `MenuItem`, `Navigator`, `sectionOf`, `TopMenu` (pills + chip + `onSearch`), and `MainActivity` (hoist catalog; dispatch the new screens — at this task they may route to a temporary `PlaceholderScreen` so the app builds; Tasks 4–6 replace those). Keep LIVE_TV/AI on `PlaceholderScreen`.
- [ ] **Step 4:** Run tests + `assembleDebug`; verify the app builds and nav compiles (screens may be placeholders this task).
- [ ] **Step 5:** `git add` the four files; commit.

---

### Task 4: Category screen (Movies/Series) — hero + genre rails

**Files:**
- Create: `app/src/main/java/com/nickesh/streamapp/services/CategoryScreen.kt`
- Create: `app/src/main/java/com/nickesh/streamapp/services/CategoryViewModel.kt`
- Create: `app/src/main/java/com/nickesh/streamapp/services/PosterRail.kt` (header + "See all →" + horizontal row of portrait poster cards; a reusable `PosterCard`)
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (dispatch `Screen.Category` to `CategoryScreen` with its view model + callbacks)
- Test: `app/src/test/java/com/nickesh/streamapp/services/CategoryViewModelTest.kt`

**Interfaces:**
- `class CategoryViewModel(kind: Kind, private val load: suspend (Kind) -> CategoryHome)` exposing `val state: StateFlow<CategoryLoad>` where `sealed interface CategoryLoad { Loading; data class Ready(CategoryHome); data class Failed(message) }`; loads on init; `fun retry()`. (Keep it simpler than `HomeViewModel` — no dwell/preview-panel.)
- `@Composable fun CategoryScreen(vm: CategoryViewModel, active: MenuItem, onSelect: (MenuItem)->Unit, onSearch: ()->Unit, onOpenTitle: (PlayableTitle)->Unit, onPlay: (PlayableTitle)->Unit, onSeeAll: (genreId: Int, name: String)->Unit)`:
  - Reuse `home/Slideshow.kt` for the hero (read its signature; feed it `state.hero`, movie/series-filtered). Hero `Play` → `onPlay` (same movie/series logic as `MainActivity.playSlide`), `More info` → `onOpenTitle`.
  - Below the hero, a vertically scrollable column of `PosterRail`s, one per `GenreRail`; each poster → `onOpenTitle`; the rail's "See all" → `onSeeAll(id, name)`.
  - Focus order: `TopMenu` ⇄ search chip ⇄ hero ⇄ rails (Down/Up), matching how `HomeScreen` wires `TopMenu`'s `onDown`/`menuFocus`. Vertical scbroll keeps the focused rail in view.
  - Loading → a lightweight placeholder; Failed → message + a focusable Retry calling `vm.retry()`.
- `PosterCard`: portrait `Tokens.CardW`×`Tokens.CardH`, Coil poster (`posterUrl`→backdrop→placeholder), optional rating/quality overlay, even white focus ring (`tvFocusable`, like `PopularRow`). Do NOT modify `home/PopularRow.kt` (keep Home stable); this is a parallel component.

**Steps:**
- [ ] **Step 1:** `CategoryViewModelTest`: given a fake loader returning a `CategoryHome`, `state` goes Loading→Ready; a loader returning all-empty → Failed (or an Empty state you then render); `retry()` re-invokes the loader. Use `kotlinx-coroutines-test`.
- [ ] **Step 2:** Run; fail.
- [ ] **Step 3:** Implement the view model, `PosterRail`/`PosterCard`, and `CategoryScreen`; dispatch it from `MainActivity` for `Screen.Category`, wiring `onSeeAll → navigator.openGenre(kind,…)`, `onSearch → navigator.openSearch(kind)`, `onOpenTitle → open`, `onPlay → playSlide`.
- [ ] **Step 4:** Run tests + `assembleDebug`.
- [ ] **Step 5:** `git add` the new files + MainActivity; commit.

---

### Task 5: "See all" genre grid (lazy-paged)

**Files:**
- Create: `app/src/main/java/com/nickesh/streamapp/services/GenreGridScreen.kt`
- Create: `app/src/main/java/com/nickesh/streamapp/services/GenreViewModel.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (dispatch `Screen.Genre`)
- Test: `app/src/test/java/com/nickesh/streamapp/services/GenreViewModelTest.kt`

**Interfaces:**
- `class GenreViewModel(kind, genreId, private val page: suspend (Kind, Int, Int) -> Pair<List<PlayableTitle>, Boolean>)` exposing `val state: StateFlow<GridState>` with `data class GridState(val titles: List<PlayableTitle>, val loading: Boolean, val atEnd: Boolean)`; `fun loadMore()` appends the next page (guards against concurrent/past-end loads, dedups by kind+tmdbId); loads page 1 on init.
- `@Composable fun GenreGridScreen(name: String, vm: GenreViewModel, active: MenuItem, onSelect, onSearch, onOpenTitle, onBack)`: header (‹ back, genre name), a focusable poster grid reusing `PosterCard`; when focus nears the last row, call `loadMore()`; empty result → empty-state message; keep the nav + chip.

**Steps:**
- [ ] **Step 1:** `GenreViewModelTest`: page 1 then `loadMore()` appends page 2 and sets `atEnd` when `hasMore=false`; `loadMore()` past end is a no-op; duplicate titles across pages are de-duplicated.
- [ ] **Step 2:** Run; fail.
- [ ] **Step 3:** Implement VM + screen; dispatch `Screen.Genre` from `MainActivity`.
- [ ] **Step 4:** Run tests + `assembleDebug`.
- [ ] **Step 5:** `git add` new files + MainActivity; commit.

---

### Task 6: Per-section Search screen

**Files:**
- Create: `app/src/main/java/com/nickesh/streamapp/services/SearchScreen.kt`
- Create: `app/src/main/java/com/nickesh/streamapp/services/SearchViewModel.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (dispatch `Screen.Search`)
- Test: `app/src/test/java/com/nickesh/streamapp/services/SearchViewModelTest.kt`

**Interfaces:**
- `class SearchViewModel(kind, private val search: suspend (Kind, String, Int) -> Pair<List<PlayableTitle>, Boolean>, private val debounceMs: Long = 300)` exposing `val state: StateFlow<SearchState>` with `data class SearchState(val query: String, val results: List<PlayableTitle>, val loading: Boolean, val atEnd: Boolean)`; `fun onQuery(text: String)` (debounces, cancels the previous search job, blank → clears results, no call); `fun loadMore()` (next page, guarded + deduped).
- `@Composable fun SearchScreen(vm, active, onSelect, onOpenTitle, onBack)`: header "Search"; a focused text field using the TV soft keyboard (a `BasicTextField`/`TextField` that opens the IME on focus) driving `vm.onQuery`; a results poster grid (reuse `PosterCard`) with lazy `loadMore`; an empty "No results" state; the nav + the active section's chip shown as active.

**Steps:**
- [ ] **Step 1:** `SearchViewModelTest` (with `kotlinx-coroutines-test` virtual time): typing within the debounce window issues ONE search for the final text; a blank query clears results and issues no search; a newer query cancels an older in-flight one (no stale results overwrite newer); `loadMore` paginates and respects `atEnd`.
- [ ] **Step 2:** Run; fail.
- [ ] **Step 3:** Implement VM + screen; dispatch `Screen.Search` from `MainActivity`, wiring `onOpenTitle → open`, `onBack → back`.
- [ ] **Step 4:** Run tests + `assembleDebug`.
- [ ] **Step 5:** `git add` new files + MainActivity; commit.
