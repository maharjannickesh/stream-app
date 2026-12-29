# Refresh polish, Countries drill-down, AI removal, Adult filter + WatchNext — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Fold six user-requested refinements into the `browse-freshness` branch: drop the per-section refresh button, turn Live Countries into a Continent→Country drill-down, replace the manual-refresh completion toast with a green/red corner pill + chime, remove the AI nav button, add a secret-phrase adult-content filter, and publish in-progress titles to the TV's system Continue Watching row.

**Architecture:** Android TV app (Jetpack Compose for TV, Media3, Coil, kotlinx coroutines/Flow). Each part is a mostly-independent slice; the two that both touch Live (Countries drill-down, adult filter application) are sequenced so the second builds on the first. The adult gate is an in-memory singleton; WatchNext uses the system `WatchNextPrograms` provider.

**Tech Stack:** Kotlin, JDK 21, Jetpack Compose for TV, Media3, androidx.tvprovider (new), kotlinx-serialization, EncryptedSharedPreferences (existing, untouched here).

**Spec:** `docs/superpowers/specs/2026-12-29-refresh-polish-and-countries-design.md`

## Global Constraints

- **Build/test:** `env JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest :app:assembleDebug` (JDK 21; system Java is wrong). Long runs under `caffeinate -dimsu`.
- **Secret-safety (hard):** never log, persist, or transmit the provider host, username, password, or a stream URL. Logs carry only `e::class.simpleName`. Caches/stores hold only ids + metadata. TMDB images are stored `tmdb:`-prefixed; play/stream URLs are rebuilt at tap. The WatchNext card and its deep-link carry only title/poster/ids/position.
- **Never touch user data:** `resume.json`, `favorites.json`, `recents.json` (cacheDir) must survive every path here untouched.
- **Adult filter:** hidden by default AND on every process launch (in-memory only, never persisted); no Settings UI; no PIN. Phrases appear nowhere in the UI.
- **Reduce-motion:** honored for the new completion-pill animation (snap instead of fade when animations are off), consistent with existing screens.
- **Commit trailers:** end each commit with `Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>` and `Claude-Session: https://claude.ai/code/session_01QuJFAaJ6DKaQ2GxtrtgyLF`.
- **No regressions:** the full suite (currently 498 green at branch tip) stays green.

## Review Focus

- **Adult phrase normalization:** "I Love Boobies ", "i  love boobies", mixed case/trailing space must still toggle; a query merely containing the phrase as a substring of a longer search should NOT. → pinned in Task 5 tests.
- **WatchNext with thin data:** a `ResumeItem` with a null poster or unknown duration must publish a valid card (skip poster / omit duration), not crash. → pinned in Task 7 tests.
- **WatchNext deep-link to a gone item:** selecting a system card whose key was already finished/cleared must open Home, not crash. → pinned in Task 7 tests.
- **Continent with zero visible countries:** when the adult gate is locked and a continent's only regions are adult, its tile count is 0 and it is dropped (no empty continent page). → pinned in Task 6 tests.
- **Gate toggle mid-view:** flipping the adult gate while a Live list is on screen re-filters it within the session (no restart) and preserves focus. → pinned in Task 6 tests (list) + on-TV check.

---

### Task 1: Remove the AI nav button

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/home/TopMenu.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/nav/Navigator.kt`
- Possibly delete: `app/src/main/java/com/nickesh/streamapp/ui/PlaceholderScreen.kt` and `Screen.Placeholder` (only if no users remain)
- Test: existing `TopMenu`/navigation tests if present; else a small nav test.

**Interfaces:**
- Produces: `enum class MenuItem { HOME, MOVIES, SERIES, LIVE_TV, SETTINGS }` (AI removed).

- [ ] **Step 1:** Grep every reference to `MenuItem.AI`, `Screen.Placeholder`, and `PlaceholderScreen`. List users.
- [ ] **Step 2:** Write/adjust a test asserting the nav renders Home/Movies/Series/Live TV pills + Settings gear and no "AI" pill (if a TopMenu test harness exists; otherwise assert `MenuItem.entries` has no `AI`).
- [ ] **Step 3:** Run it; expect fail (AI still present).
- [ ] **Step 4:** Remove `AI` from `MenuItem`; remove the `"AI"` pill block (~lines 147–151) in `TopMenu.kt`; drop the AI branch from `Navigator.selectSection`. If `Screen.Placeholder`/`PlaceholderScreen` now have zero users (Live TV is a real section), delete them and their `sectionOf` branch; otherwise leave them.
- [ ] **Step 5:** Run `:app:testDebugUnitTest :app:assembleDebug`; expect pass/compile.
- [ ] **Step 6:** Commit.

---

### Task 2: Remove the per-section refresh button (Movies/Series)

**Files:**
- Delete: `app/src/main/java/com/nickesh/streamapp/services/RefreshControl.kt` (if solely the header button)
- Modify: `app/src/main/java/com/nickesh/streamapp/services/CategoryScreen.kt`
- Possibly modify: `app/src/main/java/com/nickesh/streamapp/services/CategoryViewModel.kt`
- Test: existing CategoryScreen/CategoryViewModel tests.

**Interfaces:**
- Consumes: nothing new.
- Produces: `CategoryScreen` with the search magnifier but no refresh button; `CategoryViewModel.refreshLibrary(generation)` (the silent coordinator nudge) is **kept**.

- [ ] **Step 1:** Grep `RefreshControl`, the screen's refresh callback, and `CategoryViewModel.refresh(`. Determine whether `refresh()` + its old UPDATED/NO_CHANGES toast become unused.
- [ ] **Step 2:** Adjust the CategoryScreen test to assert no refresh control is emitted next to search (and that search + rails still render). Keep a test asserting `refreshLibrary(generation)` still works.
- [ ] **Step 3:** Run; expect fail.
- [ ] **Step 4:** Remove the refresh control from the header and its wiring. Delete `RefreshControl.kt` if unused elsewhere. If `CategoryViewModel.refresh()` + its toast are now dead, delete them; keep `refreshLibrary`.
- [ ] **Step 5:** Verify header focus still resolves (search magnifier reachable up/down). Run tests + assemble.
- [ ] **Step 6:** Commit.

---

### Task 3: Manual-refresh completion pill (green/red) + chime; drop bottom toasts

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (replace `RefreshToasts`, add the top-right pill overlay)
- Create: `app/src/main/res/raw/refresh_done.ogg`, `app/src/main/res/raw/refresh_failed.ogg` (short bundled tones)
- Possibly create: `app/src/main/java/com/nickesh/streamapp/refresh/RefreshChime.kt` (SoundPool wrapper)
- Modify: color tokens in `ui/theme/Tokens.kt` (success green / failure red border tokens) if not present
- Test: a unit test over the pill-state reducer mapping `ManualOutcome` → pill (color + text + visible), and that `Started` shows no pill.

**Interfaces:**
- Consumes: `RefreshViewModel.manualOutcome: SharedFlow<ManualOutcome>` (Started/Done/Failed) — unchanged.
- Produces: a `RefreshDonePill` composable + a pure `fun donePillFor(outcome: ManualOutcome): DonePill?` (null for Started).

- [ ] **Step 1:** Write a test: `donePillFor(Done)` = green border + "Library updated"; `donePillFor(Failed)` = red border + "Couldn't update — still using your saved library"; `donePillFor(Started)` = null.
- [ ] **Step 2:** Run; expect fail.
- [ ] **Step 3:** Implement `donePillFor`, the `RefreshDonePill` overlay aligned `TopEnd` below the Settings gear (reuse the existing pill/glass+ring styling with a colored border; respect reduce-motion: snap vs fade; auto-dismiss ~3s success / ~4s failure). Replace `RefreshToasts()` so `Started` emits nothing (chip + button already signal start), `Done`/`Failed` drive the pill. Add `RefreshChime` (SoundPool) playing `refresh_done`/`refresh_failed` on Done/Failed only (manual path only — `manualOutcome` already gates this). Generate two short, soft tones as the bundled assets.
- [ ] **Step 4:** Run the reducer test + assemble; expect pass.
- [ ] **Step 5:** Confirm the top-left "Refreshing…" chip is unchanged.
- [ ] **Step 6:** Commit.

---

### Task 4: Live Countries → Continent → Country drill-down

**Files:**
- Create: `app/src/main/java/com/nickesh/streamapp/data/Continents.kt` (enum + region-code→continent map + grouping helpers)
- Create: `app/src/main/java/com/nickesh/streamapp/live/ContinentsScreen.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/live/CountriesScreen.kt` (parameterize title; reuse for a continent's countries)
- Modify: `app/src/main/java/com/nickesh/streamapp/nav/Navigator.kt` (repurpose `LiveCountries` = continents; add `LiveContinent`)
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (route the new screens)
- Modify: `app/src/main/java/com/nickesh/streamapp/live/LiveScreen.kt` (the Countries entry now lands on continents)
- Test: `ContinentsTest.kt` (mapping + grouping), navigation test.

**Interfaces:**
- Consumes: `Region(code, name, channelCount?, categoryCount)` and the regions `LiveLoadViewModel<List<Region>>`.
- Produces:
  - `enum class Continent { AFRICA, AMERICAS, ASIA, EUROPE, MIDDLE_EAST, OCEANIA, OTHER }` with `display: String` + `glyph: String`.
  - `fun continentOf(code: String): Continent`
  - `fun groupByContinent(regions: List<Region>): List<Pair<Continent, List<Region>>>` (fixed continent order; only continents with ≥1 region).
  - `Screen.LiveCountries` = continents grid; `data class Screen.LiveContinent(val continent: String)`; `Navigator.openContinent(name)`.

- [ ] **Step 1:** Write `ContinentsTest`: `continentOf("US")==AMERICAS`, `continentOf("GB")==EUROPE`, `continentOf("AR")==AMERICAS`, `continentOf("NP")==ASIA`, `continentOf("SA")==MIDDLE_EAST`, an unknown/multi-country code → `OTHER`; `groupByContinent` returns continents in fixed order, each non-empty, countries preserved.
- [ ] **Step 2:** Run; expect fail.
- [ ] **Step 3:** Implement `Continents.kt` with a best-effort ISO-alpha2→continent seed map (Middle East broken out: SA, AE, QA, KW, BH, OM, IL, JO, LB, IQ, IR, SY, YE, PS as MIDDLE_EAST), `OTHER` catch-all. Audit the actual provider region codes present (don't guess blindly — see the AR=Argentina lesson).
- [ ] **Step 4:** Run mapping tests; expect pass.
- [ ] **Step 5:** Add `Screen.LiveContinent`, `sectionOf` branch → LIVE_TV, `Navigator.openContinent`; repurpose `openCountries()`/`LiveCountries` to the continents screen.
- [ ] **Step 6:** Build `ContinentsScreen` (reuse `LivePage`+`LiveGrid`, a `ContinentTile` with name + country count); parameterize `CountriesScreen`'s title and feed it one continent's regions; a single-country continent may open the country directly (builder's call). Route all three levels in `MainActivity`; Back pops each level.
- [ ] **Step 7:** Run tests + assemble; expect pass.
- [ ] **Step 8:** Commit.

---

### Task 5: Adult filter — detection, in-memory gate, secret-phrase search hook

**Files:**
- Create: `app/src/main/java/com/nickesh/streamapp/data/AdultFilter.kt` (regexes + `isAdult` + `matchPhrase`)
- Create: `app/src/main/java/com/nickesh/streamapp/data/AdultGate.kt` (in-memory singleton)
- Modify: `app/src/main/java/com/nickesh/streamapp/live/LiveSearchViewModel.kt` and `app/src/main/java/com/nickesh/streamapp/services/SearchViewModel.kt` (intercept phrases at submit)
- Modify: MainActivity/search hosts for a brief, discreet confirmation toast
- Test: `AdultFilterTest.kt`, `AdultGateTest.kt`.

**Interfaces:**
- Produces:
  - `object AdultFilter { fun isAdult(name: String): Boolean; fun matchPhrase(query: String): AdultToggle? }` where `enum class AdultToggle { REVEAL, HIDE }`.
  - `object AdultGate { val unlocked: StateFlow<Boolean>; fun reveal(); fun hide() }` (default false, in-memory only).

- [ ] **Step 1:** Write `AdultFilterTest`: `isAdult("XXX Movies")`, `isAdult("FR - XXX")`, `isAdult("Playboy TV")` true; `isAdult("Action")`, `isAdult("Documentary")` false. `matchPhrase("i love boobies")==REVEAL`, `matchPhrase(" I Love  Boobies ")==REVEAL` (normalize trim+collapse-space+lowercase), `matchPhrase("i hate boobies")==HIDE`, `matchPhrase("batman")==null`, `matchPhrase("i love boobies movie")==null` (exact phrase only). `AdultGateTest`: default false; `reveal()`→true; `hide()`→false.
- [ ] **Step 2:** Run; expect fail.
- [ ] **Step 3:** Implement `AdultFilter` with the two verbatim regexes + region-prefix pattern from the spec (case-insensitive), a normalizing `matchPhrase`, and `AdultGate` as a plain in-memory `MutableStateFlow` singleton.
- [ ] **Step 4:** Run; expect pass.
- [ ] **Step 5:** In both search view-models, at the point a query is committed, call `AdultFilter.matchPhrase(query)`; on non-null, `AdultGate.reveal()/hide()`, emit a brief discreet confirmation (neutral wording — never echo the phrase or a prominent "adult"), clear/close the search, and return without running the query.
- [ ] **Step 6:** Run tests + assemble; expect pass.
- [ ] **Step 7:** Commit.

---

### Task 6: Apply the adult gate to the Live surfaces

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/data/LiveCatalog.kt` (or the Live view-models) to filter by name when locked
- Modify: Live landing/section/country view-models + `ContinentsScreen` counts (Task 4) to observe `AdultGate.unlocked`
- Modify: `app/src/main/java/com/nickesh/streamapp/live/LiveSearchViewModel.kt` (filter results when locked)
- Test: Live filtering tests.

**Interfaces:**
- Consumes: `AdultFilter.isAdult`, `AdultGate.unlocked` (Task 5); `groupByContinent` (Task 4).

- [ ] **Step 1:** Write tests: with the gate locked, a region/category/channel whose name `isAdult` is excluded from content sections, continent/country lists, counts, and search results; with it unlocked, included. A continent whose only regions are adult has count 0 and is dropped when locked. Toggling the gate flips a produced list without re-fetch.
- [ ] **Step 2:** Run; expect fail.
- [ ] **Step 3:** Thread `AdultGate.unlocked` into the Live producers: filter cached lists by `!isAdult(name)` when locked, `combine`-ing content flows with the gate so a toggle re-filters live (no re-fetch, no restart). Continent/country counts reflect the filtered set. Filter Live search results likewise.
- [ ] **Step 4:** Run tests + assemble; expect pass.
- [ ] **Step 5:** Confirm focus preservation on toggle is feasible (list identity/keys unchanged) — note for the on-TV check.
- [ ] **Step 6:** Commit.

---

### Task 7: Publish in-progress titles to the TV Continue Watching row (WatchNext)

**Files:**
- Modify: `app/build.gradle` / `gradle/libs.versions.toml` (add `androidx.tvprovider:tvprovider`)
- Modify: `app/src/main/AndroidManifest.xml` (WRITE/READ_EPG_DATA perms; resume deep-link intent-filter on MainActivity)
- Create: `app/src/main/java/com/nickesh/streamapp/watchnext/WatchNextPublisher.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/player/PlayerScreen.kt` (publish on exit; remove on finish)
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (handle the resume deep-link on create + onNewIntent)
- Test: `WatchNextPublisherTest.kt` (pure mapping of `ResumeItem` → program fields + deep-link URI; thin-data cases), deep-link parse test.

**Interfaces:**
- Consumes: `ResumeItem(key, kind, streamId, container, tmdbId, title, image, season?, episode?, positionMs?, durationMs?)` (confirm fields), `ResumeStore.find/remove/inProgress`, `xtream.resumeUrl(...)`, `expandImage(...)`.
- Produces: `class WatchNextPublisher(context)` with `publish(item, positionMs, durationMs)`, `remove(key)`, `sync(current)`; a pure `fun resumeKeyFrom(uri: Uri): String?` and `fun resumeDeepLink(key: String): Uri`.

- [ ] **Step 1:** Write `WatchNextPublisherTest`: mapping a `ResumeItem` yields type CONTINUE, title, `internalProviderId==key`, `lastPlaybackPositionMillis==positionMs`, `intentUri==resumeDeepLink(key)`; a null image → no poster set (no crash); unknown duration → duration omitted. `resumeKeyFrom(resumeDeepLink("abc"))=="abc"`; `resumeKeyFrom(malformed)==null`.
- [ ] **Step 2:** Run; expect fail.
- [ ] **Step 3:** Add the dependency; implement `WatchNextPublisher` (ContentResolver upsert de-duped by `internalProviderId`, delete by same; all I/O off main thread; failures caught, logged as `e::class.simpleName`). Implement the pure URI helpers. Keep mapping logic pure/testable, Android-provider calls thin.
- [ ] **Step 4:** Run mapping tests; expect pass.
- [ ] **Step 5:** Manifest: add perms + the `streamapp://resume` intent-filter. `PlayerScreen`: call `publish(...)` on exit with the final position/duration; call `remove(key)` where the ≥0.95 finish path calls `ResumeStore.remove`. `MainActivity`: on create + `onNewIntent`, parse the resume key, `ResumeStore.find(key)`, start playback via the existing resume path seeking to the saved position; missing key → open Home.
- [ ] **Step 6:** Run full `:app:testDebugUnitTest :app:assembleDebug`; expect pass.
- [ ] **Step 7:** Commit.

---

## Notes for execution

- Run tasks in order (1→7). Tasks 1, 2 are standalone deletions; 4 then 6 both touch Live (sequence matters); 3 then 7 both touch `MainActivity`.
- After Task 7: whole-feature review on the most capable model over the plan range, then on-TV verification of every part, then revisit the merge with the user.
