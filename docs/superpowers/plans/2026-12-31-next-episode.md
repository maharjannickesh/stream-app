# Play-Next-Episode + Next-in-Continue-Watching Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a "Play next episode" button in the last 15s of a series episode, and make the next episode appear in Continue Watching when an episode finishes.

**Architecture:** A `ResumeItem.queued` flag marks a next episode promoted to Continue Watching at 0 progress. A pure `nextEpisode(...)` picks the following episode (rolling across seasons). The player resolves, once and lazily, a `PlaybackExtras(sources, next)` — reusing the existing provider-lookup pattern — then shows the button near the end and promotes the next episode on finish. `Navigator.replaceTop` swaps one episode's player for the next.

**Tech Stack:** Kotlin, Jetpack Compose for TV, Media3, kotlinx.serialization. JDK 21. Build: `caffeinate -dimsu env JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest` and `:app:assembleDebug`.

**Spec:** docs/superpowers/specs/2026-12-31-next-episode-design.md

## Global Constraints

- **Secret-safety (absolute):** never log, persist, or transmit a stream URL, provider host, username, password, or provider stream id. Any provider lookup to resolve the next episode runs off the main thread and logs only `e::class.simpleName` (follow the existing `sourcesFor`/`orNull` pattern in MainActivity.kt). The queued Continue-Watching entry is an ordinary `ResumeItem` (ids + TMDB-image metadata), identical in kind to what is stored today.
- **Back-compat:** `ResumeItem.queued` must default to `false` so existing `resume.json` deserializes unchanged.
- **No behavior change for movies or live**: no "Play next" button, `next` is null; movie source resolution unchanged.
- **One card per series:** the series resume key stays `series-<tmdbId>`; promoting the next episode reuses that key (finished card → queued-next card).
- **Shipped build must equal the device-tested build.** Do not fix cosmetic-only review minors after the TV test unless asked.

## Review Focus

- **End of series:** finishing the very last episode (last number of the highest season) must leave no button and queue nothing — the series leaves Continue Watching as today. (Task 1 tests.)
- **Season boundary:** finishing the last episode of a non-final season queues the next season's first episode. (Task 1 tests.)
- **Specials (season 0):** a `bySeason` containing season 0 must not crash or misorder; next from season 0's last episode is season 1's first. (Task 1 tests.)
- **Queued item then played:** once a queued next episode is actually played and crosses `STARTED_MIN`, it must save as a normal (non-queued) progress entry, not stay queued forever. (Task 1 `progressToSave` test.)
- **Resume path with no loaded episode list:** opening the next-episode button from a Continue-Watching resume (player launched with only a `ResumeItem`) must still resolve the next episode via the catalog. (Task 2 wiring; verified on device.)

---

### Task 1: Data model + pure next-episode logic

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/data/ResumeStore.kt` (add `queued` field; `inProgress` filter)
- Modify: `app/src/main/java/com/nickesh/streamapp/data/Resume.kt` (`progressToSave` clears `queued`)
- Create: `app/src/main/java/com/nickesh/streamapp/data/NextEpisode.kt` (pure `nextEpisode(...)`)
- Modify/Create test: `app/src/test/java/com/nickesh/streamapp/data/NextEpisodeTest.kt`, extend `ResumeStoreTest.kt` and the existing resume-logic test for `progressToSave`.

**Interfaces:**
- Produces: `ResumeItem.queued: Boolean` (default false); `fun nextEpisode(bySeason: Map<Int, List<ProviderEpisode>>, season: Int, number: Int): ProviderEpisode?`
- Consumes: existing `ResumeItem`, `ProviderEpisode(id, season, number, title, container)`, constants `STARTED_MIN`, `DONE`.

- [ ] **Step 1: Write failing tests.**
  - `nextEpisode`: next number within a season; rolls to first episode of the next season when at a season's last; returns null at the series' last episode; with season 0 present, next from S0's last episode is S1E1; seasons are taken in ascending numeric order regardless of map order; unknown `(season, number)` returns null.
  - `ResumeStore.inProgress()`: an item with `queued = true` and position 0 is returned; a finished item (`progress >= DONE`) is still excluded; a normal mid-progress item is still returned; ordering by `updatedAt` unchanged.
  - `progressToSave(...)`: when `playing.queued == true`, the returned item has `queued == false` (real progress clears queued).
- [ ] **Step 2: Run them, confirm they fail.** `... :app:testDebugUnitTest --tests "*NextEpisodeTest" --tests "*ResumeStoreTest" --tests "*ResumeLogic*"` (adjust to the actual resume-logic test class name).
- [ ] **Step 3: Implement.** Add `val queued: Boolean = false` to `ResumeItem` (place it among the serialized fields with a default). Update `inProgress()` to `filter { it.queued || (it.progress >= STARTED_MIN && it.progress < DONE) }`. In `progressToSave`, set `queued = false` on the copied item. Add `NextEpisode.kt` with the pure function (sort seasons ascending; find current season's episodes sorted by number; the next higher number, else the first episode of the next season in the sorted season list, else null).
- [ ] **Step 4: Run tests, confirm pass.**
- [ ] **Step 5: Commit** (`git add` the named files only).

---

### Task 2: PlaybackExtras resolver + Navigator.replaceTop (wiring, no UI yet)

**Files:**
- Create: `app/src/main/java/com/nickesh/streamapp/player/PlaybackExtras.kt` (`PlaybackExtras`, `NextEpisode` holders; a builder from provider data)
- Modify: `app/src/main/java/com/nickesh/streamapp/player/SourceResolution.kt` (reuse `episodeSourcesFrom`; add next-episode source helper if useful)
- Modify: `app/src/main/java/com/nickesh/streamapp/nav/Navigator.kt` (add `replaceTop`)
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (`sourceLoaderFor` → `extrasLoaderFor` returning `PlaybackExtras`; extend `sourcesFor` into an episode resolver that also returns the next episode; thread the new type through the `play`/`playFromLink` call sites and `Screen.Player`)
- Modify: `app/src/main/java/com/nickesh/streamapp/nav/Navigator.kt` `Screen.Player.sourceLoader` → `extrasLoader: (suspend () -> PlaybackExtras)?`
- Test: `app/src/test/java/com/nickesh/streamapp/nav/NavigatorTest.kt` (replaceTop); extend the Main/source resolution test if present.

**Interfaces:**
- Produces:
  - `data class NextEpisode(val url: String, val label: String, val resume: ResumeItem, val sources: List<PlayerSource>)`
  - `data class PlaybackExtras(val sources: List<PlayerSource>, val next: NextEpisode?)`
  - `Navigator.replaceTop(screen: Screen)` — replaces the last stack entry (no-op semantics matching `push` for equality not required; it always replaces).
  - `MainActivity.extrasLoaderFor(resume: ResumeItem?, sources: List<PlayerSource>): (suspend () -> PlaybackExtras)?`
- Consumes: `nextEpisode(...)` (Task 1), `episodeResume`, `episodeSourcesFrom`, `movieSourcesFrom`, `xtream.seriesEpisodes`, `xtream.episodeUrl`, `CatalogIndex.matcher().copies(...)`.

- [ ] **Step 1: Write failing tests.** `NavigatorTest`: `replaceTop` swaps the top screen, keeps stack size, and Back still works. A small unit around the episode resolver if it can be isolated purely (e.g. given a `bySeason` + current season/number, it produces a `NextEpisode` with the right label "S2 E1" and the next episode's url via a stub `episodeUrl`; null at series end).
- [ ] **Step 2: Run, confirm fail.**
- [ ] **Step 3: Implement.**
  - `PlaybackExtras.kt`: the two data classes + a pure builder `nextEpisodeFrom(current: ResumeItem, bySeasonByCopy: List<Pair<ProviderEntry, Map<Int, List<ProviderEpisode>>>>, episodeUrl, sourceLabelOf): NextEpisode?` that: finds the next `ProviderEpisode` via `nextEpisode(...)` from the first copy that has the current episode, builds the next `ResumeItem` by copying `current` (title/tmdbId/poster/backdrop/kind) and setting season/number/streamId/container/subLabel/positionMs=0/updatedAt, builds the next episode's `url` and its `sources` across copies via `episodeSourcesFrom`.
  - `Navigator.replaceTop`: `_stack.value = _stack.value.dropLast(1) + screen`.
  - Rename `Screen.Player.sourceLoader` → `extrasLoader` (type `suspend () -> PlaybackExtras`); update `equals`/`hashCode` note (loader already excluded).
  - MainActivity: turn `sourcesFor` into `playbackExtrasFor(resume, index, xtream): PlaybackExtras` — for a movie: `PlaybackExtras(movie sources, null)`; for an episode: fetch series copies + their `seriesEpisodes` once (as today, capped at `MAX_SOURCES_TRIED`), compute current-episode sources **and** `nextEpisodeFrom(...)`. `extrasLoaderFor` returns `{ playbackExtrasFor(...) }`. Update the `play` lambda, `playFromLink`, and `Screen.Player` construction to pass `extrasLoader`. The immediate `sources` param stays for movies opened from the Title page (wrap into `PlaybackExtras(sources, null)` where the player needs it — see Task 3).
- [ ] **Step 4: Run tests + `:app:assembleDebug`, confirm green.**
- [ ] **Step 5: Commit** (named files only).

---

### Task 3: Player button + on-finish promotion

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/player/PlayerScreen.kt`
- Test: `app/src/test/java/com/nickesh/streamapp/player/*` — a pure helper `shouldShowNextButton(live, durationMs, positionMs, hasNext): Boolean` with tests (extract so it is testable without Compose).

**Interfaces:**
- Consumes: `PlaybackExtras`, `NextEpisode` (Task 2), `onPlayNext: (NextEpisode) -> Unit`, `extrasLoader`.
- Produces: `fun shouldShowNextButton(live: Boolean, durationMs: Long, positionMs: Long, hasNext: Boolean): Boolean` (true when not live, duration > 0, remaining ≤ `NEXT_WINDOW_MS` = 15_000, hasNext).

- [ ] **Step 1: Write failing test** for `shouldShowNextButton`: false when live; false when duration unknown (≤0); false when no next; false when > 15s remain; true at exactly 15s remaining and less.
- [ ] **Step 2: Run, confirm fail.**
- [ ] **Step 3: Implement.**
  - Change `PlayerScreen` signature: replace `sources`/`sourceLoader` with the immediate `sources: List<PlayerSource>` plus `extrasLoader: (suspend () -> PlaybackExtras)?` and add `onPlayNext: (NextEpisode) -> Unit = {}`. Resolve extras in the existing `LaunchedEffect(url)` (when `sources` empty and loader present): set `resolvedSources = withPlaying(extras.sources, url)` and `next = extras.next`.
  - Track player position/duration for the window check: poll in the existing 5s save loop is too coarse — add a lightweight state updated from a `Player.Listener`/periodic `withFrameNanos` or a 1s tick while playing, feeding `shouldShowNextButton`. Keep it cheap (only matters near the end; a 1s `delay` loop gated on `player.isPlaying` is acceptable).
  - Render a focusable **"▶ Play next episode"** button (reuse `PillButton` or a glass pill consistent with the player's other overlays) at the bottom-end of the player `Box` when `shouldShowNextButton(...)`. Pressing it calls `onPlayNext(next!!)`. Ensure it can take D-pad focus over the PlayerView (request focus when it appears) and does not fight the Media3 controls; Back should not be captured by it.
  - On-finish promotion: in `saveAndPublish()` (runs on dispose and ON_STOP), after the existing `save()`: if the just-saved finished item had `progress >= DONE` and `next != null`, build the queued item `next.resume.copy(queued = true, updatedAt = now)` and call `store.upsert(it)` + `watchNext.publish(it)`. Guard so it runs once and only for a genuine finish (use the position/duration or the `save()` result). Do not promote for movies/live (next is null there).
- [ ] **Step 4: Run tests + `:app:assembleDebug`, confirm green.**
- [ ] **Step 5: Commit** (named files only).

---

### Task 4: Wire onPlayNext + render queued card in Continue Watching

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (`PlayerScreen` call site: pass `onPlayNext` that `navigator.replaceTop(Screen.Player(next.url, next.label, next.resume, sources = next.sources, extrasLoader = extrasLoaderFor(next.resume, next.sources)))`)
- Modify: `app/src/main/java/com/nickesh/streamapp/home/ContinueRow.kt` (hide the progress bar when `progress <= 0f`, keep sub-label)
- Modify: `app/src/main/java/com/nickesh/streamapp/watchnext/WatchNextPublisher.kt` (`belongsInRow`: include `item.queued`)
- Test: extend `WatchNextPublisherTest`/`*belongsInRow*` test; a `ContinueRow` logic test only if a pure helper exists.

**Interfaces:**
- Consumes: `Navigator.replaceTop`, `extrasLoaderFor`, `NextEpisode`, `ResumeItem.queued`.

- [ ] **Step 1: Write failing test** for `belongsInRow`: a `queued` item with position 0 returns true; a finished item still false; unchanged for normal items.
- [ ] **Step 2: Run, confirm fail.**
- [ ] **Step 3: Implement.** Pass `onPlayNext` at the `PlayerScreen` call site. In `ContinueRow`, render no progress bar when `item.progress <= 0f` (a queued/just-started card), keeping the "S1 · E4" sub-label and artwork. In `WatchNextPublisher.belongsInRow`, return `item.queued || (item.progress >= STARTED_MIN && item.progress < DONE)`.
- [ ] **Step 4: Run tests + `:app:assembleDebug`, confirm green.**
- [ ] **Step 5: Commit** (named files only).

---

## Notes for the executor
- Build/test under `caffeinate -dimsu env JAVA_HOME=$(/usr/libexec/java_home -v 21)`.
- Stage only the named files per task (never `git add -A`).
- The whole-branch final review (opus) must confirm: secret-safety across the branch, the five Review-Focus behaviors, no regression to movie/live playback, and that existing `resume.json` still deserializes.
