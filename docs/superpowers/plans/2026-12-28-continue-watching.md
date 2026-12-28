# Continue Watching Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development. Tasks 1 and 2 are INDEPENDENT and run in PARALLEL (wave 1); Tasks 3 and 4 run after (wave 2), also parallel to each other.

**Goal:** A "Continue Watching" row above Most Popular that shows titles/episodes the user left partway through, with a progress bar, resuming playback from where they stopped.

**Architecture:** A local, secret-safe `ResumeStore` (cacheDir JSON) records playback progress per title. The player writes progress as it plays and resumes from the saved position. The home draws a `ContinueRow` above Most Popular, loaded from the store; the below-hero area becomes vertically scrollable so both rows are reachable under the 2/3 hero. No telemetry — progress stays on-device.

**Tech Stack:** Kotlin 2.2.10, Compose for TV, Media3 ExoPlayer, kotlinx.serialization, JDK 21. Build: `caffeinate -dimsu env JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest :app:assembleDebug`.

**Spec:** the conversation + the approved Continue-Watching mockup. Base branch: `home-screen` @ 83eff9e.

## Global Constraints

- **Secret-safe store:** persist only ids and metadata needed to rebuild the stream URL at play time (kind, tmdbId, provider stream id, season/episode numbers, positionMs, durationMs, title, posterUrl, backdropUrl). NEVER store a built stream URL or the Xtream password. File `cacheDir/resume.json`, atomic temp+rename write.
- **No telemetry/analytics/location.** Progress never leaves the device.
- **No live blur**; frosted-glass tokens from `ui/theme/Tokens.kt`; no amber `0xFFFFB020`.
- Reuse existing play-URL builders (`XtreamClient.movieUrl`/`episodeUrl`); do not duplicate URL logic.

## Shared interface (pin this so wave-1 tasks agree)

```kotlin
// data/ResumeStore.kt
enum class ResumeKind { MOVIE, EPISODE }
@Serializable data class ResumeItem(
    val key: String,            // "movie-<tmdbId>" or "series-<tmdbId>" (one card per title; latest episode wins)
    val kind: ResumeKind,
    val tmdbId: Int,
    val title: String,          // show title
    val posterUrl: String?,
    val backdropUrl: String?,
    val subLabel: String?,      // e.g. "S1 · E3" for an episode, null for a movie
    val streamId: Int,          // provider stream id used to rebuild the play URL at play time
    val container: String,      // stream container extension (e.g. "mp4"/"mkv") — needed to rebuild the URL
    val season: Int? = null,
    val episode: Int? = null,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
) { val progress: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f }

class ResumeStore(cacheDir: java.io.File) {
    fun upsert(item: ResumeItem)                 // replaces the entry with the same key; drops it if finished (progress >= DONE)
    fun remove(key: String)
    fun inProgress(): List<ResumeItem>           // STARTED (progress in MIN..DONE), most-recent updatedAt first, capped at MAX
}
// constants: STARTED_MIN = 0.03f (or 30s), DONE = 0.95f, MAX = 10  (cap the row at 10 items)
```

## Review Focus

- A title watched to the end (>= DONE) must NOT appear in the row (and is removed from the store).
- Resuming an item starts at its saved position, not 0; finishing it then removes it from the row.
- The store survives app restart and never persists a stream URL or password (grep the JSON in a test).
- With the row present, both Continue Watching and Most Popular are reachable under the 2/3 hero (vertical scroll), focus moves hero→Continue→Most Popular and back, and the pinned nav still works.
- An empty store shows NO Continue row (home looks exactly as today).

---

### Task 1 (WAVE 1, parallel with Task 2): ResumeStore — model, persistence, in-progress query

**Files:** Create `app/src/main/java/com/nickesh/streamapp/data/ResumeStore.kt`; Test `app/src/test/java/com/nickesh/streamapp/data/ResumeStoreTest.kt`.

**Interfaces:** Produces the `ResumeItem`/`ResumeStore` above (the single source of truth for later tasks).

- [ ] Write failing tests: upsert then `inProgress` returns it; a second upsert with the same key replaces (not duplicates); an item at progress >= DONE is dropped on upsert and never returned; `inProgress` filters out progress < STARTED_MIN, sorts by `updatedAt` desc, caps at MAX; persistence round-trips across a new `ResumeStore` on the same dir; the written JSON contains no "http" / stream URL / password (assert the file text has none). Run red.
- [ ] Implement `ResumeStore` with kotlinx.serialization to `cacheDir/resume.json`, atomic temp+rename, tolerant of a missing/corrupt file (returns empty). Run green.
- [ ] Commit (stage ResumeStore.kt + ResumeStoreTest.kt).

### Task 2 (WAVE 1, parallel with Task 1): ContinueRow UI component

**Files:** Create `app/src/main/java/com/nickesh/streamapp/home/ContinueRow.kt`. Consumes the `ResumeItem` data class (define against the interface above; do NOT depend on `ResumeStore` persistence).

**Interfaces:** `@Composable fun ContinueRow(items: List<ResumeItem>, onResume: (ResumeItem) -> Unit, firstFocus: FocusRequester? = null, modifier: Modifier = Modifier)` — a keyed `LazyRow` of **landscape 16:9 cards** (reuse `Tokens` card sizing; backdropUrl→posterUrl→placeholder, Crop) each with a **thin progress bar** across the bottom (filled to `item.progress`, `Tokens.Accent`), the title, and `subLabel` when present; white focus ring (`tvFocusable`/`ringedPill` style); click → `onResume(item)`. Mirror `PopularRow`'s focus/scroll-into-view patterns. No dwell/preview panel on this row (selecting resumes playback).

- [ ] Build the composable with a `@Preview`-style harness or a small screenshot on the emulator (fake items) showing the landscape cards + progress bars + focus ring.
- [ ] Build green; commit (stage ContinueRow.kt).

### Task 3 (WAVE 2, parallel with Task 4): player writes + restores progress

**Files:** Modify `player/PlayerScreen.kt` (and `MainActivity.kt` wiring so the player has a `ResumeStore` and the `ResumeItem` identity for what's playing).

- [ ] On playback, periodically (e.g. every ~5s) and on exit/pause, `upsert` the current `ResumeItem` with live `positionMs`/`durationMs`; when progress passes DONE, the store drops it.
- [ ] When opening a title/episode that has a saved position, seek to it on start (resume), unless finished.
- [ ] Build green; a unit test for the progress→upsert mapping if feasible; commit.

### Task 4 (WAVE 2, parallel with Task 3): home integration + vertical scroll

**Files:** Modify `home/HomeScreen.kt`, `home/HomeViewModel.kt` (load `inProgress()` + refresh on return from the player), `MainActivity.kt` (provide `ResumeStore`), and the home layout.

- [ ] Below the 2/3 hero, make the rows area a vertical scroll (TvLazyColumn/Column + verticalScroll) with Continue Watching FIRST (only when `inProgress()` is non-empty) then Most Popular; focus moves hero→Continue→Most Popular and back; the pinned nav stays; panel/dwell behavior on Most Popular unchanged.
- [ ] Load the resume list in the view model; refresh it when Home is re-entered from the player (so a just-watched item appears/updates). Empty list → no Continue row, home identical to today.
- [ ] `onResume(item)` rebuilds the play URL from the stream id (movie or episode) and pushes the Player at the saved position.
- [ ] Build green; emulator screenshots (row present + focus moving between rows); commit.
