# Player OK-pause + Subtitle cache + Recent searches — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Three independent quality-of-life changes to the xStream TV app: (1) OK toggles play/pause when the player controls are hidden; (2) the one subtitle the user selects during playback is cached on disk (7 days, or until the title leaves Continue Watching); (3) the Movies/Series search shows up to 5 recent-search chips, each removable, with a Clear all.

**Architecture:** Jetpack Compose for TV + Media3. New on-disk stores follow the app's existing idiom (a small class over a file in cacheDir/filesDir, atomic temp-rename writes, never throws). Pure helpers are extracted for unit testing; UI/Media3 wiring is thin around them.

**Tech Stack:** Kotlin, Media3 1.4.1 (ExoPlayer/PlayerView), kotlinx.serialization, OkHttp, JUnit.

**Spec:** This plan is its own spec (the user approved the design in chat and asked to proceed without a separate design doc).

## Global Constraints

- **Secret-safety (ABSOLUTE):** never log, persist, or transmit a stream URL, provider host, username, password, or provider streamId. Provider/subtitle lookups log only `e::class.simpleName`. New caches persist only non-secret data (subtitle file bytes; the user's own typed search strings; resume `key` = `movie-<tmdbId>`/`series-<tmdbId>`). Never read or exfiltrate user-data files.
- **Fail-open, never block playback:** any subtitle-cache failure (download, disk, parse) falls back to the original remote subtitle URL and plays; it never throws to the player.
- **Do not change existing behavior beyond the three features.** Existing tests stay green. Follow the app's existing store/file idiom (see `ResumeStore.kt`, `WatchlistStore.kt`).
- Build/test: `caffeinate -dimsu env JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest :app:assembleDebug`.

## Review Focus

- OK-pause must not fire when a panel (subtitle/source picker) or the Play-next button holds focus — those take focus off the PlayerView, which is the natural gate; confirm the key listener only acts while the PlayerView itself is focused and the controls are hidden. (Task 1)
- A subtitle cache hit must serve the correct file for the resumed title/language; a stale or wrong-key file must never be served for a different title. Keying is `resume key + language + format`. (Task 2)
- Subtitle-cache eviction must actually run: the 7-day TTL sweep is the guaranteed backstop even if the leave-Continue-Watching purge is missed. (Task 2)
- Recent searches must never record a blank/partial query as junk, must dedup case-insensitively, and must cap at 5 most-recent-first. (Task 3)
- Focus traversal: recent-search chips must be reachable by D-pad and UP must return to the search field; removing the last chip or Clear all must not strand focus. (Task 3)

---

### Task 1: OK toggles play/pause when controls are hidden

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/player/PlayerScreen.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/player/PlaybackExtras.kt` (add the pure helper)
- Test: `app/src/test/java/com/nickesh/streamapp/player/PlaybackExtrasTest.kt`

**Interfaces:**
- Produces: `fun togglesPlayOnOk(keyCode: Int, controlsShown: Boolean): Boolean` — true iff `keyCode` is an OK key (`KeyEvent.KEYCODE_DPAD_CENTER`, `KEYCODE_ENTER`, `KEYCODE_NUMPAD_ENTER`) and `!controlsShown`.

- [ ] **Step 1: Write the failing test** in `PlaybackExtrasTest.kt`:
```kotlin
// togglesPlayOnOk: only an OK key, only while controls are hidden
assertTrue(togglesPlayOnOk(KeyEvent.KEYCODE_DPAD_CENTER, controlsShown = false))
assertTrue(togglesPlayOnOk(KeyEvent.KEYCODE_ENTER, controlsShown = false))
assertFalse(togglesPlayOnOk(KeyEvent.KEYCODE_DPAD_CENTER, controlsShown = true))
assertFalse(togglesPlayOnOk(KeyEvent.KEYCODE_DPAD_DOWN, controlsShown = false))
```
(KeyEvent constants are plain ints available in unit tests via `android.view.KeyEvent`; if the test runtime lacks them, use the literal ints 23/66/160/20 with a comment.)

- [ ] **Step 2: Run the test, verify it fails** (`togglesPlayOnOk` undefined).

- [ ] **Step 3: Implement `togglesPlayOnOk`** in `PlaybackExtras.kt`.

- [ ] **Step 4: Wire it into the PlayerView** in `PlayerScreen.kt`. In the `PlayerView(it).apply { … }` factory, after `this.player = player`, add `setOnKeyListener { _, keyCode, event -> if (event.action == KeyEvent.ACTION_DOWN && togglesPlayOnOk(keyCode, isControllerFullyVisible)) { player.playWhenReady = !player.playWhenReady; true } else false }`. `isControllerFullyVisible` is the PlayerView getter. Returning false for every other case preserves Media3's default (a key reveals the controls). The listener only fires while the PlayerView is focused, so an open picker or the focused Play-next button is unaffected. Live playback may pause the same way (it already has a pause button).

- [ ] **Step 5: Run `:app:testDebugUnitTest` and `:app:assembleDebug`** — both pass.

- [ ] **Step 6: Commit** (stage only the three named files).

---

### Task 2: Cache the selected subtitle

**Files:**
- Create: `app/src/main/java/com/nickesh/streamapp/data/SubtitleCache.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/player/PlayerScreen.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (construct the cache, thread it to the player, sweep on startup, purge on Continue-Watching removal)
- Modify: `app/src/main/java/com/nickesh/streamapp/home/HomeViewModel.kt` (purge on `removeFromContinue`) — if the purge is cleaner elsewhere, the implementer may wire it where `ResumeStore.remove` is called for a user removal, but it must run on a user removal.
- Test: `app/src/test/java/com/nickesh/streamapp/data/SubtitleCacheTest.kt`

**Interfaces:**
- Consumes: `data class Subtitle(url, display, language, format)` (data/WyzieClient.kt); `ResumeItem.key` (data/ResumeStore.kt).
- Produces:
  - `class SubtitleCache(root: File, fetch: suspend (String) -> ByteArray?, ttlMs: Long = 7L*24*60*60*1000)`:
    - `suspend fun localUri(key: String, subtitle: Subtitle): String` — returns a `file://…` URI to a cached copy of the subtitle bytes, downloading via `fetch(subtitle.url)` and writing on a miss; on any failure (fetch returns null, disk error) returns `subtitle.url` unchanged. Never throws.
    - `fun purge(key: String)` — delete every cached subtitle for that resume key.
    - `fun sweep()` — delete cached files whose `lastModified` is older than `ttlMs`.
  - Layout: `root/<sha256(key)>/<sha256(language|format)>.sub` so `purge(key)` deletes one subdirectory and `sweep()` walks all. Bytes written atomically (temp + rename). Secret-safe: stores only subtitle bytes; keys are hashes of non-secret ids; logs nothing but `e::class.simpleName`.

- [ ] **Step 1: Write failing tests** in `SubtitleCacheTest.kt` using a fake `fetch` (no network):
```kotlin
// miss downloads and caches; hit does not fetch again
var calls = 0
val cache = SubtitleCache(tmpDir, fetch = { calls++; "WEBVTT\n".toByteArray() })
val uri1 = cache.localUri("movie-1", sub(lang = "en"))
assertTrue(uri1.startsWith("file://"))
assertEquals(1, calls)
cache.localUri("movie-1", sub(lang = "en")); assertEquals(1, calls) // served from cache
// fetch failure falls back to the remote url
val failing = SubtitleCache(tmpDir2, fetch = { null })
assertEquals(remoteUrl, failing.localUri("movie-2", sub(url = remoteUrl)))
// purge(key) removes that title's cache; sweep() removes files older than ttl
cache.purge("movie-1"); cache.localUri("movie-1", sub(lang = "en")); assertEquals(2, calls)
```
Plus a `sweep()` test that back-dates a cached file's `lastModified` beyond a tiny `ttlMs` and asserts it is gone (and a fresh one survives).

- [ ] **Step 2: Run the tests, verify they fail.**

- [ ] **Step 3: Implement `SubtitleCache`.**

- [ ] **Step 4: Use the cache in `PlayerScreen.pick`.** The selected subtitle's track URL must come from the cache. Change the private `Player.addSubtitle` to take the track URL explicitly, e.g. `addSubtitle(streamUrl: String, subtitle: Subtitle, trackUrl: String, position: Long = currentPosition)`, and build the `SubtitleConfiguration` from `trackUrl` (MIME still from `subtitle.format`/`subtitle.url`). In `pick`, resolve `val local = subtitleCache.localUri(item.key, subtitle)` off the main thread (launch in `scope`, `withContext(Dispatchers.IO)`), then `save()` and `player.addSubtitle(currentUrl, subtitle, local)`; keep `added = subtitle` (the remote-url Subtitle, for picker identity/highlight) and remember `addedTrackUrl = local`. In `switchTo`, re-add with `player.addSubtitle(source.url, it, addedTrackUrl ?: it.url, position)`. `subtitleCache` is a new parameter of the player composable.

- [ ] **Step 5: Wire in `MainActivity`.** Build `SubtitleCache(File(cacheDir, "subs"), fetch = { url -> runCatching { OkHttpClient()… download bytes }.getOrNull() }, )` once (reuse the existing OkHttp if one is at hand; the fetch must log nothing and return null on failure). Pass it to the player composable. Call `subtitleCache.sweep()` once on startup (off the main thread). On a user Continue-Watching removal (the path that calls `ResumeStore.remove` / `HomeViewModel.removeFromContinue`), also call `subtitleCache.purge(key)`.

- [ ] **Step 6: Run `:app:testDebugUnitTest` and `:app:assembleDebug`** — pass.

- [ ] **Step 7: Commit** (stage only the named files).

---

### Task 3: Recent-search chips on Movies/Series search

**Files:**
- Create: `app/src/main/java/com/nickesh/streamapp/data/RecentSearchStore.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/services/SearchViewModel.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/services/InlineSearch.kt` (the `SearchResults` empty-query branch)
- Modify: `app/src/main/java/com/nickesh/streamapp/services/CategoryScreen.kt` (thread the new params)
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (provide the store-backed state + commit on open-title)
- Test: `app/src/test/java/com/nickesh/streamapp/data/RecentSearchStoreTest.kt`

**Interfaces:**
- Consumes: `Kind` (data); `SearchState` (services/SearchViewModel.kt).
- Produces:
  - `fun updatedRecents(existing: List<String>, add: String, max: Int = 5): List<String>` — trims `add`; returns `existing` unchanged if it is blank; otherwise moves it to the front, dedups case-insensitively, caps at `max`.
  - `class RecentSearchStore(file: File, max: Int = 5)`: `fun recent(kind: Kind): List<String>`, `fun add(kind: Kind, query: String)`, `fun remove(kind: Kind, query: String)`, `fun clear(kind: Kind)`. Persists a `Map<Kind,List<String>>` to one JSON file (filesDir), atomic temp-rename, never throws, missing/corrupt → empty.
  - `SearchViewModel` gains: a `RecentSearchStore?` (injected, null keeps existing tests working), `val recent: StateFlow<List<String>>`, `fun commit()` (adds the current non-blank trimmed `query` to recents when `results` is non-empty), `fun removeRecent(q: String)`, `fun clearRecents()`. `commit()` is also safe to call on collapse.

- [ ] **Step 1: Write failing tests** in `RecentSearchStoreTest.kt`:
```kotlin
assertEquals(listOf("b","a"), updatedRecents(listOf("a"), "b"))
assertEquals(listOf("a","b"), updatedRecents(listOf("b","a"), "A")) // case-insensitive move-to-front
assertEquals(listOf("a"), updatedRecents(listOf("a"), "   "))       // blank ignored
assertEquals(5, updatedRecents(List(5){ "q$it" }, "new").size)       // capped
```
Plus a store round-trip test: add across two kinds, `remove`, `clear`, reload from the same file and assert the persisted per-kind lists.

- [ ] **Step 2: Run the tests, verify they fail.**

- [ ] **Step 3: Implement `updatedRecents` + `RecentSearchStore`.**

- [ ] **Step 4: Extend `SearchViewModel`** with the store, `recent` flow, and `commit`/`removeRecent`/`clearRecents` (no-ops when the store is null).

- [ ] **Step 5: Recent-search chips in `SearchResults`** (InlineSearch.kt). Add params `recent: List<String>`, `onRunRecent: (String) -> Unit`, `onRemoveRecent: (String) -> Unit`, `onClearRecents: () -> Unit`. In the `state.query.isBlank()` branch: when `recent` is non-empty render a "Recent searches" row of up to 5 chips (reuse `PillButton`/the app's chip look), each chip running `onRunRecent(q)`, with a small ✕ affordance calling `onRemoveRecent(q)` and a trailing "Clear all" calling `onClearRecents()`; otherwise keep the existing `Message("Type a title to search.")`. Chips are D-pad focusable; UP returns to the field (`fieldFocus`); removing the last chip or Clear all returns focus to the field.

- [ ] **Step 6: Thread params through `CategoryScreen` and provide state in `MainActivity`:** feed `recent` from `SearchViewModel.recent`; wire `onRunRecent` to the VM's `onQuery`; `onRemoveRecent`/`onClearRecents` to the VM. Call `vm.commit()` when the user opens a title from search results, and when the inline search collapses with results shown.

- [ ] **Step 7: Run `:app:testDebugUnitTest` and `:app:assembleDebug`** — pass.

- [ ] **Step 8: Commit** (stage only the named files).
