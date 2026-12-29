# Browse freshness, refresh, loader & rename — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make Movies/Series paint instantly from a 24h cache and fill in progressively, add an on-demand per-section refresh, replace the cold-load skeleton/spinner with an orbiting-dots loader, give the Live TV hero a teal→blue gradient floor, and rename the app to “xStream.”

**Architecture:** Mirror the existing Home instant-paint path (`HomeCache` + `HomeViewModel.fetchHome/refreshInBackground/applyRefresh`) for the Movies/Series sections; add a progressive (Flow) cold-load to `ServicesRepository`; add age-bypassing `refresh()` paths to `ProviderCatalog` and `LiveCatalog` for manual refresh; add a shared loader composable and new gradient tokens. All disk caches keep the project idiom (temp-rename, age, catch IO then IllegalArgument, generation guard where account-scoped) and the secret-safety rules.

**Tech Stack:** Kotlin 2.2.10, JDK 21, Jetpack Compose for TV, Media3, Coil, kotlinx.serialization. Build: `JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest :app:assembleDebug`.

**Spec:** `docs/superpowers/specs/2026-12-29-browse-freshness-and-loader-design.md`

## Global Constraints

- **Secret-safety (#1):** never persist or log the provider host, username, password, or any stream URL. Caches store ids/metadata only; the play URL is rebuilt at tap. Logs carry only `e::class.simpleName`.
- **Cache idiom:** atomic temp-file + `renameTo`, an age check, `catch (IOException)` then `catch (IllegalArgumentException)`; the account-scoped generation guard where a cache belongs to an account (as in `LiveCatalog`).
- **Package unchanged:** `com.nickesh.streamapp` (`applicationId` must not change).
- **Tokens** (`ui/theme/Tokens.kt`): bg `#0A0C11`, surface `#12151C`, accent `#E8ECF2`, text `#F2F4F8`, secondary `#9AA3B2`, success `#8FD89F`. New: `Teal = Color(0xFF39D6B0)`, `Blue = Color(0xFF4F8BF0)`.
- **Reduce-motion:** respect it wherever the app already does (`ANIMATOR_DURATION_SCALE == 0` / system remove-animations) — loader and refresh spinner included.
- **TV D-pad:** every new focusable must be reachable and must not trap/mis-route focus.
- **No live blur** anywhere.

## Review Focus

- A corrupt/half-written `browse_*.json` is treated as no cache, never a crash → pinned in Task 3.
- A forced refresh returning the identical id-set yields “No changes”, advances the cache timestamp, leaves the screen unchanged, no flicker → pinned in Task 5.
- A refresh in flight when the user leaves the section is cancelled with no stale write and no toast on a dead screen → pinned in Task 5.
- An account change during a forced refresh: the generation guard stops the old account’s data being written back → pinned in Tasks 4 and 7.
- Live hero with no artwork shows the gradient floor, never flat black; with artwork it is unchanged → pinned in Task 7.

---

### Task 1: Rename the app to “xStream”

**Files:**
- Modify: `app/src/main/res/values/strings.xml` (`app_name`)
- Grep-and-check: any in-app wordmark text (`grep -rn "stream-app\|Stream App\|streamapp" app/src/main/java` for a *visible* label — the package references are not the display name and must stay)
- Test: `app/src/test/.../AppNameTest.kt` (or assert the resource via an existing resource test if one exists)

**Interfaces:** Produces nothing other code consumes; display-only.

- [ ] **Step 1:** Write a failing test asserting the `app_name` string resource equals `xStream` (read it via a small test that parses `strings.xml`, or a Robolectric/context test if the suite already uses one; otherwise a unit test over the raw resource file).
- [ ] **Step 2:** Run it — expect FAIL.
- [ ] **Step 3:** Set `app_name` to `xStream`; update any *visible* wordmark Text found (do **not** change `applicationId`/package).
- [ ] **Step 4:** Run the test — expect PASS.
- [ ] **Step 5:** `./gradlew :app:assembleDebug`; commit.

### Task 2: Gradient tokens + orbiting-dots loader

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/ui/theme/Tokens.kt` (add `Teal`, `Blue`)
- Create: `app/src/main/java/com/nickesh/streamapp/ui/LoadingIndicator.kt`
- Test: `app/src/test/.../ui/LoadingIndicatorTest.kt` (logic only — e.g. a `pure` helper computing dot alpha/offset from a progress fraction, and a reduce-motion branch returning the static layout)

**Interfaces:**
- Produces: `@Composable fun LoadingIndicator(modifier: Modifier = Modifier, reduceMotion: Boolean, caption: String? = "Loading your library…")` — four dots orbiting a center, tinted `Teal`→`Blue`; under `reduceMotion` renders static (no rotation). Factor any timing/offset math into a pure function so it is testable.

- [ ] **Step 1:** Write failing tests for the pure helper (dot positions/alpha across the cycle; reduce-motion returns the static arrangement).
- [ ] **Step 2:** Run — expect FAIL.
- [ ] **Step 3:** Add `Teal`/`Blue` tokens; implement `LoadingIndicator` using the helper, animated via `rememberInfiniteTransition` (gated off when `reduceMotion`).
- [ ] **Step 4:** Run tests — expect PASS.
- [ ] **Step 5:** `assembleDebug`; commit.

### Task 3: `BrowseCache` (Movies/Series disk cache)

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/data/ServicesRepository.kt` (add `@Serializable` to `CategoryHome` and `GenreRail`)
- Create: `app/src/main/java/com/nickesh/streamapp/data/BrowseCache.kt`
- Test: `app/src/test/.../data/BrowseCacheTest.kt`

**Interfaces:**
- Consumes: `CategoryHome`, `GenreRail`, `PlayableTitle` (already `@Serializable`), `Kind`.
- Produces: `class BrowseCache(cacheDir: File, now: () -> Long = System::currentTimeMillis)` with `fun read(kind: Kind): CategoryHome?` and `fun write(kind: Kind, home: CategoryHome)`. Files `browse_movie.json` / `browse_series.json`, **age 24h**. Pattern is `HomeCache.kt` verbatim in structure (temp-rename, age via `builtAt`, catch IOException then IllegalArgumentException).

- [ ] **Step 1:** Write failing tests: round-trip for each kind; `read` returns null past 24h; a corrupt file → null (no throw); **secret-safety** — assert the serialized JSON for a sample `CategoryHome` contains no `http`/password/stream-URL (only tmdb image paths + ids), mirroring the Home cache guarantee.
- [ ] **Step 2:** Run — expect FAIL.
- [ ] **Step 3:** Add `@Serializable` to `CategoryHome`/`GenreRail`; implement `BrowseCache` mirroring `HomeCache`.
- [ ] **Step 4:** Run — expect PASS.
- [ ] **Step 5:** `assembleDebug`; commit.

### Task 4: Progressive load + `ProviderCatalog.refresh()`

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/data/ServicesRepository.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/data/ProviderCatalog.kt`
- Test: `app/src/test/.../data/ServicesRepositoryTest.kt` (extend), `ProviderCatalogTest.kt` (extend/create)

**Interfaces:**
- Produces on `ServicesRepository`:
  - `fun categoryHomeStream(kind: Kind): Flow<CategoryHome>` — emits the hero first, then a growing `CategoryHome` as each genre rail resolves (empty rails dropped, per-rail failure tolerated). Terminal emission is the complete result.
  - `suspend fun refresh(kind: Kind): CategoryHome` — forces: invalidate the cached matcher, re-fetch via `ProviderCatalog.refresh()`, re-fetch the TMDB lists, return the complete section.
  - keep existing `categoryHome`/`genrePage`/`search`.
- Produces on `ProviderCatalog`: `suspend fun refresh(): List<ProviderEntry>` — re-fetch ignoring age and rewrite (keeps the lock + write path).

- [ ] **Step 1:** Write failing tests: `categoryHomeStream` emits in order hero → +rail → … with a fake `TitleSource` whose rails resolve on a controlled dispatcher (assert the first emission has the hero and no rails, a later one has ≥1 rail); `ProviderCatalog.refresh()` re-fetches even when a fresh cache exists and rewrites it; `refresh()` honors the generation guard (no write after a clear).
- [ ] **Step 2:** Run — expect FAIL.
- [ ] **Step 3:** Implement the Flow (channel/`flow {}` emitting growing snapshots), `refresh(kind)`, and `ProviderCatalog.refresh()`.
- [ ] **Step 4:** Run — expect PASS.
- [ ] **Step 5:** `assembleDebug`; commit.

### Task 5: `CategoryViewModel` — instant-paint, background & forced refresh

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/services/CategoryViewModel.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (inject `BrowseCache`; VM factory; clear `browse_*.json` in `rebuild`)
- Test: `app/src/test/.../services/CategoryViewModelTest.kt` (extend)

**Interfaces:**
- Consumes: `BrowseCache` (Task 3), `categoryHomeStream`/`refresh` (Task 4).
- Produces: unchanged `state: StateFlow<CategoryLoad>` plus a refresh entry point `fun refresh()` and a one-shot refresh-result signal for the toast, e.g. `val refreshResult: SharedFlow<RefreshOutcome>` where `enum RefreshOutcome { UPDATED, NO_CHANGES, FAILED }`. Mirror `HomeViewModel.fetchHome`: read cache → `Ready(cached)` + background refresh; else collect `categoryHomeStream` into a growing `Ready`. A non-empty refresh replaces content and rewrites the cache; compare the section’s title-id set to decide `UPDATED` vs `NO_CHANGES`.

- [ ] **Step 1:** Write failing tests: with a seeded cache, first state is `Ready(cached)` immediately and a background refresh replaces it; with no cache, state grows as the stream emits; `refresh()` emits `UPDATED` when the id-set differs and `NO_CHANGES` when identical (timestamp still advanced); leaving the screen cancels an in-flight refresh with no stale write.
- [ ] **Step 2:** Run — expect FAIL.
- [ ] **Step 3:** Implement; wire `BrowseCache` + `browse_*.json` clearing into `MainActivity`.
- [ ] **Step 4:** Run — expect PASS.
- [ ] **Step 5:** `assembleDebug`; commit.

### Task 6: `CategoryScreen` — loader + inline refresh (Option B)

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/services/CategoryScreen.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/services/InlineSearch.kt` (host the refresh icon beside the magnifier; hide on expand)
- Test: a small pure helper test if any logic is extracted (e.g. refresh-icon visibility from search progress); UI itself verified on-TV.

**Interfaces:**
- Consumes: `LoadingIndicator` (Task 2), `CategoryViewModel.refresh()`/`refreshResult` (Task 5).
- Produces: no new cross-task interface.

- [ ] **Step 1:** If logic is extracted (refresh hidden when `searchProgress > 0`), write a failing test for it.
- [ ] **Step 2:** Run — expect FAIL (or note none needed and say why).
- [ ] **Step 3:** Replace the cold-load branch (`CategoryLoad.Loading` with nothing cached) with `LoadingIndicator`; add the refresh icon beside the search magnifier under the active pill (fitted to pill width), hidden while search is expanded, reusing the `returningFromSearch` focus guard; on press call `refresh()`, show a spinner on the icon, then a glass toast from `refreshResult` (“Updated” / “No changes”). Never blanks the content.
- [ ] **Step 4:** Run tests; `assembleDebug`.
- [ ] **Step 5:** Commit.

### Task 7: Live TV — gradient hero, inline refresh, background-refresh-on-open

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/data/LiveCatalog.kt` (add `refresh`/age-bypass)
- Modify: `app/src/main/java/com/nickesh/streamapp/live/LiveViewModel.kt` (or `LiveLoadViewModel.kt`) — `refresh()` + background revalidate on open
- Modify: `app/src/main/java/com/nickesh/streamapp/live/LiveHero.kt` and `LiveScreen.kt` (gradient floor; loader; refresh control)
- Test: `app/src/test/.../data/LiveCatalogTest.kt` (extend), live VM test (extend)

**Interfaces:**
- Consumes: `LoadingIndicator`, `Teal`/`Blue` (Task 2).
- Produces: `LiveCatalog` gains a forced path — `suspend fun categories(force: Boolean)` / `channels(id, force)` or a `refresh()` — that ignores age and rewrites under the generation guard. Live VM gains `fun refresh()` and a background revalidate kicked on open (bounded to categories + the landing’s content-section channels).

- [ ] **Step 1:** Write failing tests: `LiveCatalog` forced path re-fetches despite a fresh cache and rewrites; the generation guard still blocks a write after `clear`; the live VM `refresh()` re-pulls and the landing swaps in.
- [ ] **Step 2:** Run — expect FAIL.
- [ ] **Step 3:** Implement the forced path, VM refresh + on-open revalidate; in the hero, replace the **plain** floor with the teal→blue gradient (EPG/TMDB/logo tiers unchanged); wire the loader on cold load and the refresh control beside Live search.
- [ ] **Step 4:** Run tests; `assembleDebug`.
- [ ] **Step 5:** Commit.

### Task 8: Settings — “Refresh all content”

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (extract a `clearContentCaches()` helper from `rebuild`’s clearing; a public “refresh all” entry that clears catalogs but keeps `resume.json`, favorites, recents, then re-pulls via `recreate()`)
- Modify: `app/src/main/java/com/nickesh/streamapp/ui/settings/SettingsScreen.kt` and `SettingsLogic.kt` (the action + any pure decision)
- Test: `app/src/test/.../ui/settings/SettingsLogicTest.kt` (extend) — the helper clears `provider_catalog.json`, `home_content.json`, `browse_movie.json`, `browse_series.json`, and the `LiveCatalog` files, and does **not** target `resume.json`.

**Interfaces:**
- Consumes: `BrowseCache` filenames (Task 3), `LiveCatalog.clear` (existing).

- [ ] **Step 1:** Write a failing test over the pure list of files the “refresh all” clearing targets (includes the four catalog files + live prefix; excludes `resume.json`).
- [ ] **Step 2:** Run — expect FAIL.
- [ ] **Step 3:** Extract the helper; add the Settings “Refresh all content” row (ACCOUNT·IPTV section) with a brief confirmation toast; re-pull after clearing.
- [ ] **Step 4:** Run tests; `assembleDebug`.
- [ ] **Step 5:** Commit.

---

## Notes for execution

- **Sequential, one worktree.** `secrets.properties` is git-ignored, so a fresh worktree cannot build/test — parallel worktrees are not usable here (same ruling as Phase 4 / Live TV). Run tasks in order 1→8 in a single worktree.
- **Order rationale:** 2 and 3 and 4 are independent foundations; 5 needs 3+4; 6 needs 2+5; 7 needs 2; 8 needs 3. 1 is independent (do first).
- After Task 8: whole-branch review on the most capable model, one fix wave, scoped re-review, then an **on-TV pass on the Chromecast** (10.0.0.3) before any merge to `home-screen` — same gate the user set for Live TV.
