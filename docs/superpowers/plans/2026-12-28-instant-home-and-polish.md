# Instant Home + Polish Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the TV home paint instantly from a cached copy of the last-built home, refresh it in the background and swap the fresh data in live, cap Most Popular at 10, and apply two design-review fixes (reduce-motion gating, single amber accent).

**Architecture:** The home already builds `HomeContent(slides, popular)` of `PlayableTitle` (a `TitleSummary` + its `List<ProviderEntry>` provider sources; `ProviderEntry` holds only the provider's numeric stream id, no URL/password). We persist that built `HomeContent` to disk. On launch, if a cached copy exists we render it immediately (no skeleton) and kick a background rebuild that writes a fresh cache and swaps the new lists into the live UI, preserving the user's focus by stable title key. The pure home reducer gains a `Rebind` event and a `reduceMotion` flag; the UI reads them.

**Tech Stack:** Kotlin, Jetpack Compose for TV, kotlinx.serialization (JSON to `cacheDir`), coroutines, Media3 (unchanged here).

**Spec:** docs/design/2026-12-28-home-screen-brief.md (home design) + the 2026-12-28 apple-design review in-conversation (the two design fixes).

## Global Constraints

- Package `com.nickesh.streamapp`. No telemetry/analytics/location.
- **Secrets:** never log or persist the Xtream password or any stream/provider URL. The home cache may store only `TitleSummary` + `ProviderEntry` (ids, names, tmdbId, container/quality/language) — never a built stream URL. The URL is still rebuilt at play time from the in-memory credentials.
- Pure logic is unit-tested (TDD); UI changes are verified by a real-TV/emulator screenshot.
- Cache writes are atomic (temp file + rename), mirroring `ProviderCatalog`.
- `Most Popular` shows at most **10** titles.
- Instant paint must never block on the provider catalog parse. First run with no cache still shows the skeleton + its existing "first launch can take a minute" line.
- Live swap must preserve the focused item when it still exists in the refreshed list, and never crash when it does not (clamp).

## Review Focus

- Showing a **stale** cached home whose cached provider sources are dead → a card plays nothing. Acceptable for one session; the background refresh replaces it. Covered by Task 2's live-swap test (fresh content replaces stale).
- A refreshed list that **drops the focused title** → focus must clamp, not crash (Task 2 reducer `Rebind` clamp test).
- A refreshed list that is **empty / Failed** while a good cache is on screen → keep showing the cache, do not blank it (Task 2: background refresh applies only `Ready`).
- `reduceMotion` on → the carousel must not auto-advance and must not slide-animate (Task 2 reducer test + Task 3 UI).
- Corrupt or future-dated cache file → `read()` returns null, never throws (Task 1 test).

---

### Task 1: Serialization, Popular cap, and the home cache store

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/data/Models.kt` (annotate `TitleSummary`)
- Modify: `app/src/main/java/com/nickesh/streamapp/data/CatalogMatcher.kt` (annotate `PlayableTitle`)
- Modify: `app/src/main/java/com/nickesh/streamapp/data/HomeRepository.kt` (annotate `HomeContent`, cap popular at 10)
- Create: `app/src/main/java/com/nickesh/streamapp/data/HomeCache.kt`
- Test: `app/src/test/java/com/nickesh/streamapp/data/HomeCacheTest.kt`, and add a cap assertion to the existing `HomeRepository` test.

**Interfaces:**
- Consumes: `HomeContent(slides: List<PlayableTitle>, popular: List<PlayableTitle>)`, `PlayableTitle(summary, sources)`, `TitleSummary`, `ProviderEntry` (already `@Serializable`).
- Produces: `class HomeCache(cacheDir: File, now: () -> Long = System::currentTimeMillis)` with `fun read(): HomeContent?` and `fun write(content: HomeContent)`. Add `const val POPULAR_LIMIT = 10` to `HomeRepository.kt`.

- [ ] **Step 1: Failing test — cap.** In the existing HomeRepository test, add `load_capsPopularToTen`: a fake catalog/TMDB that would yield 15 playable popular titles → `content.popular.size == 10` and `content.slides` still ≤ 6.
- [ ] **Step 2: Failing tests — HomeCacheTest.** `writeThenRead_roundTrips` (write a `HomeContent` with 2 slides/3 popular incl. a title with multiple sources and null fields → read returns an equal `HomeContent`); `read_absent_returnsNull`; `read_corrupt_returnsNull` (write garbage bytes); `read_tooOld_returnsNull` (a `now` 8 days after write); `read_recent_returnsContent` (within 7 days).
- [ ] **Step 3: Run the tests, verify they fail** (`caffeinate -dimsu env JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest`). Expect compile/assertion failures.
- [ ] **Step 4: Implement.** Add `@Serializable` to `TitleSummary`, `PlayableTitle`, `HomeContent` (import `kotlinx.serialization.Serializable`). In `HomeRepository.load`, replace `popular = matcher.playable(popular)` with `popular = matcher.playable(popular).take(POPULAR_LIMIT)`; add `const val POPULAR_LIMIT = 10`. Write `HomeCache`: a `home_content.json` in `cacheDir` holding `@Serializable private data class Cached(val builtAt: Long, val content: HomeContent)`; `write` encodes atomically (temp + `renameTo`, drop on `IOException`); `read` decodes, returns `content` only when `now() - builtAt in 0..HOME_MAX_AGE_MS` (`HOME_MAX_AGE_MS = 7 * 24 * 60 * 60 * 1000L`), returning null on `IOException`/`IllegalArgumentException`. Mirror `ProviderCatalog`'s structure.
- [ ] **Step 5: Run tests, verify pass.**
- [ ] **Step 6: Commit** (`git add` the five named files; message `feat: serializable home content, popular cap at 10, home cache store`).

---

### Task 2: Instant paint, background refresh, and live swap

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/home/HomeState.kt` (add `reduceMotion` to state + `advance` gate; add `HomeEvent.Rebind`)
- Modify: `app/src/main/java/com/nickesh/streamapp/home/HomeViewModel.kt` (cache-first load, background refresh, live swap, reduceMotion source)
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (construct `HomeCache`, pass it + a `reduceMotion` lambda into the ViewModel)
- Test: the existing `HomeState`/reducer test and `HomeViewModel` test (add the cases below). If a `HomeViewModel` test does not exist, create `app/src/test/java/com/nickesh/streamapp/home/HomeViewModelTest.kt` driving it with fakes.

**Interfaces:**
- Consumes: Task 1's `HomeCache`. `initialHomeState(slideCount, popularCount, nowMs, reduceMotion: Boolean = false)`.
- Produces: `HomeEvent.Rebind(slideCount: Int, popularCount: Int, slide: Int, thumb: Int, nowMs: Long)`; `HomeState.reduceMotion: Boolean`; `val PlayableTitle.key`-based resolution. `HomeViewModel(loadHome, loadDetails, cache: HomeCache, reduceMotion: () -> Boolean)`.

- [ ] **Step 1: Failing reducer tests.** `rebind_updatesCountsAndClampsIndices` (state in ROW thumb=7 → `Rebind(popularCount=5,...thumb=2)` gives popularCount 5, thumb 2, zone ROW, `thumbFocusedAtMs == nowMs`); `rebind_thumbPastEnd_clamps` (Rebind with popularCount smaller than thumb → thumb coerced to last index, no crash); `rebind_preservesZoneAndReduceMotion`; `reduceMotion_tickNeverAdvances` (state with `reduceMotion = true`, slideCount 3 → repeated `Tick` well past `ADVANCE_MS` keeps `slide == 0`); `reduceMotion_false_stillAdvances` (regression).
- [ ] **Step 2: Failing ViewModel tests** (pure-wiring with fakes and an injected clock): `cachePresent_emitsReadyImmediately_noLoading` (cache returns content → first non-initial `load` value is `Ready`, skeleton skipped); `cacheAbsent_showsLoadingThenReady_writesCache` (cache empty → `Loading` then `Ready`, and `cache.write` called once); `refreshReady_swapsListsLive` (cache present, then background `loadHome` returns different content → `load` becomes the new `Ready`, `cache.write` called, and a focused ROW thumb whose key survives keeps that key after the swap); `refreshFailed_keepsCachedContent` (background `loadHome` returns `Failed` → `load` stays the cached `Ready`).
- [ ] **Step 3: Run, verify fail.**
- [ ] **Step 4: Implement.**
  - `HomeState`: add `val reduceMotion: Boolean = false`; set it in `initialHomeState`; in `advance`, return `this` early when `reduceMotion` is true (never auto-advance). Add `HomeEvent.Rebind` and a reduce branch: `copy(slideCount = e.slideCount, popularCount = e.popularCount, slide = e.slide.coerceIn(0, maxOf(0, e.slideCount - 1)), thumb = e.thumb.coerceIn(0, maxOf(0, e.popularCount - 1)), thumbFocusedAtMs = e.nowMs.takeIf { zone == Zone.ROW && e.popularCount > 0 }, panelOpen = panelOpen && zone == Zone.ROW && e.popularCount > 0, lastAdvanceMs = e.nowMs)` (zone and reduceMotion preserved by `copy`).
  - `HomeViewModel`: new ctor params `cache: HomeCache`, `reduceMotion: () -> Boolean`. `fetchHome()`: `val cached = cache.read()`. If non-null → set `_load` to `Ready(cached)`, `_state` to `initialHomeState(cached.slides.size, cached.popular.size, now(), reduceMotion())`, prefetch slide details, then call `refreshInBackground()`. If null → existing `Loading` → `loadHome()` path, and on `Ready` also `cache.write(content)` and use `reduceMotion()` in `initialHomeState`. `refreshInBackground()`: `viewModelScope.launch { val r = loadHome(); if (r is HomeLoad.Ready) { cache.write(r.content); applyRefresh(r.content) } }` — a `Failed`/`Loading` result is ignored (keep the cache on screen). `applyRefresh(content)`: compute the new slide/thumb indices from the current `_state` focused keys against the new lists (a small pure helper `rebindIndex(oldIndex, oldList, newList): Int` that returns the new index of the old item's key, else `oldIndex` clamped), set `_load` to `Ready(content)`, `send(HomeEvent.Rebind(content.slides.size, content.popular.size, newSlide, newThumb, now()))`, and prefetch the newly-focused slide's details. Keep the password-safe detail logging.
  - `MainActivity`: build `HomeCache(applicationContext.cacheDir)`, pass it and `reduceMotion = { Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }` into the `HomeViewModel`.
- [ ] **Step 5: Run tests, verify pass.**
- [ ] **Step 6: Commit** (`git add` the named files + test; message `feat: instant home from cache, background refresh with live focus-preserving swap`).

---

### Task 3: Design fixes — reduce-motion UI and single amber accent

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/home/Slideshow.kt` (honor `reduceMotion` in the slide transition)
- Modify: `app/src/main/java/com/nickesh/streamapp/home/HomeScreen.kt` (pass `state.reduceMotion` to `Slideshow` if not already threaded)
- Modify: `app/src/main/java/com/nickesh/streamapp/home/TopMenu.kt` (AI button to the single amber/system treatment)
- Modify: `app/src/main/java/com/nickesh/streamapp/ui/theme/Tokens.kt` (remove `AiAccent` if it becomes unused)

**Interfaces:**
- Consumes: `HomeState.reduceMotion` (Task 2).

- [ ] **Step 1: Slideshow reduce-motion.** Thread a `reduceMotion: Boolean` into the slideshow composable from `state.reduceMotion`. When true, make the slide change instant/snappy: use `Crossfade(..., animationSpec = tween(0))` (or `snap()`), so there is no sliding/cross-dissolve motion; when false, keep the current `tween(CROSSFADE_MS)`. (Auto-advance itself is already stopped by the Task 2 reducer gate; this removes the *visual* transition too.) Leave focus-driven dwell behavior unchanged.
- [ ] **Step 2: AI button single accent.** In `TopMenu.kt`, drop the purple: pass the AI `MenuButton` the default `tint = Tokens.Text` (keep the `SparkleIcon` as its distinguisher), and remove the `tint == Tokens.AiAccent` branch in `MenuButton`'s `fill`. Amber stays reserved for the primary Play action, focus, and the "TRENDING TODAY" eyebrow. If `Tokens.AiAccent` is now referenced nowhere (grep), remove the token.
- [ ] **Step 3: Build + full suite** (`caffeinate -dimsu env JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest :app:assembleDebug`). All prior + new tests green.
- [ ] **Step 4: Screenshot verify** on the emulator at 1920x1080 (TV may be off): home renders with the AI button in the neutral/amber system treatment (no purple), menu unchanged otherwise.
- [ ] **Step 5: Commit** (`git add` the named files; message `feat: reduce-motion slide transition and single amber accent`).

---

## Self-review notes
- Spec coverage: instant paint (T2), background refresh + live swap (T2), Popular=10 (T1), reduce-motion (T2 logic + T3 UI), single accent (T3), secret-safety (constraint + T1 cache stores no URL). Hero scrim from the review is already implemented in `Slide()`, so it is intentionally out of scope.
- Type consistency: `HomeCache.read/write(HomeContent)`, `HomeEvent.Rebind` fields, `initialHomeState(..., reduceMotion)` match across tasks.
- The whole provider catalog parse stays on the background path; first paint from cache never calls `ProviderCatalog.entries()`.
