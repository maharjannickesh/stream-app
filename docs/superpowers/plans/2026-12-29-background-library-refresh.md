# Background Library Refresh (Phase 1) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make library refresh happen in the background without blocking the screen, and serve the cached catalog instantly at any age (stale-while-revalidate), so the TV stays usable while the ~5.5-min provider fetch runs behind it.

**Architecture:** A retained, app-lifetime `RefreshViewModel` (the coordinator) runs a single-flight background refresh that re-fetches the provider catalog, atomically rebuilds the one shared `CatalogIndex`, and refreshes Live — exposing a `RefreshState` the UI turns into a "Refreshing…" chip and start/finish toasts. `ProviderCatalog` becomes stale-while-revalidate: it returns the cached catalog whatever its age and only fetches when there is no cache. A resume-time trigger refreshes behind the served content when the cache is near/over age.

**Tech Stack:** Kotlin, Jetpack Compose for TV, AndroidX Lifecycle (ViewModel/StateFlow), kotlinx coroutines/Flow. Build: `env JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest :app:assembleDebug` (under `caffeinate -dimsu`).

**Spec:** `docs/superpowers/specs/2026-12-29-background-library-refresh-design.md` (Phase 1 sections).

## Global Constraints

- **Secret-safety:** never persist or log provider host/username/password/stream URLs. Caches store only ids/metadata. Logs carry only `e::class.simpleName` (e.g. `"Refresh failed: ${e::class.simpleName}"`). Existing idiom in `HomeRepository`/`ServicesRepository`.
- **Do not hold two full copies of the 240k-entry catalog in memory at once** — the whole point of the shared index. A rebuild builds the new matcher, then drops the old on swap.
- **Never delete the user's own data on a refresh:** watch progress (`resume.json`), favorites, recents are untouched by every refresh path. The refresh path must not call `clearContentCaches` or any store `clear()`.
- **No account-change regressions:** `ProviderCatalog`'s existing generation guard (companion `diskLock`/`clears`) must still gate every catalog write; a refresh in flight across an account change must not write the new account's cache.
- Local git repo, **no remote**. Copy `local.properties` + `secrets.properties` into the worktree to build (both gitignored). Keep all existing tests green.
- Coroutine idiom already in the repo: cancellation (`CancellationException`) is rethrown, never swallowed; VMs take injected `suspend` function params (not concrete clients) so they are testable with `runTest`.

## Review Focus

- **First-ever launch, no cache:** `ProviderCatalog.entries()` must still fetch (there is nothing to serve), and the resume-time trigger must NOT fire a coordinator refresh when there is no cache (age is null). → Task 1 (`entries` fetches when no cache), Task 5 (`shouldRefreshOnResume(null, _) == false`).
- **Refresh failure (provider down):** the coordinator ends in `Failed`, the index is NOT rebuilt (old content stays), and the finish toast says so. → Task 3.
- **Double-tap / concurrent trigger:** single-flight — a `refresh()` while one is running is ignored; exactly one run. → Task 3.
- **Matcher swap mid-browse:** a reader calling `matcher()` during a `rebuild()` always gets a complete matcher (old or new), never a partially-built one. → Task 2.
- **Stale cache is served, not re-fetched synchronously:** `entries()` returns a >24 h cache without blocking on the network. → Task 1.
- **User data untouched:** the refresh path touches only catalog + Live + index, never `resume.json`/favorites/recents (no `clearContentCaches`). → Task 5 (verify `refreshAllContent` no longer clears caches/recreates).

---

### Task 1: ProviderCatalog stale-while-revalidate

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/data/ProviderCatalog.kt`
- Test: `app/src/test/java/com/nickesh/streamapp/data/ProviderCatalogTest.kt`

**Interfaces:**
- Produces: `suspend fun entries(): List<ProviderEntry>` — now returns the cached catalog whatever its age if a readable cache exists, and fetches (and writes) only when there is none. `suspend fun ageMs(): Long?` — the cache's age in ms from its `fetchedAt`, or null when there is no readable cache. `suspend fun refresh(): List<ProviderEntry>` unchanged (force-fetch, write, return).
- Consumes: existing `Cached(fetchedAt, entries)`, `read`/`fetch`/`write`, `now`, `MAX_AGE_MS`.

- [ ] **Step 1: Write failing tests**

```kotlin
// returns a cache older than MAX_AGE without fetching
@Test fun entries_returnsStaleCache_withoutFetching() // seed a Cached with fetchedAt = now()-25h; client that throws if called; assert entries() == seeded, client never called
@Test fun entries_fetchesWhenNoCache()                 // no file; client returns listOf(entry); assert entries()==that and file now written
@Test fun ageMs_isNullWithoutCache_andReflectsFetchedAt() // null before; after a write at t, ageMs() ≈ now()-t within tolerance (inject now)
@Test fun refresh_alwaysFetches_evenWithFreshCache()   // fresh cache present; refresh() still calls client and returns the new list
```

- [ ] **Step 2: Run tests, verify they fail**

Run: `./gradlew :app:testDebugUnitTest --tests "com.nickesh.streamapp.data.ProviderCatalogTest"` — Expected: FAIL (stale path still returns null; `ageMs` unresolved).

- [ ] **Step 3: Implement**

Split `read()` into `private fun readCached(): Cached?` (parse the file, no age filter; same IOException/IllegalArgumentException → null). Then `entries()` = `readCached()?.entries ?: fetch()`; add `suspend fun ageMs(): Long? = lock.withLock { withContext(Dispatchers.IO) { readCached()?.let { now() - it.fetchedAt } } }`. Keep `MAX_AGE_MS` only as the public staleness threshold (exposed as `const`/companion for callers), no longer gating `entries()`.

- [ ] **Step 4: Run tests, verify pass**

Run the same command — Expected: PASS. Then run the full `ProviderCatalogTest` to confirm no existing test regressed (the previous "expired → refetch on entries()" expectation, if any, is updated to the new stale-serve behavior as part of this task).

- [ ] **Step 5: Commit** (`fix: ProviderCatalog serves cached catalog at any age (stale-while-revalidate)`)

---

### Task 2: CatalogIndex.rebuild

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/data/CatalogIndex.kt`
- Test: `app/src/test/java/com/nickesh/streamapp/data/CatalogIndexTest.kt`

**Interfaces:**
- Produces: `suspend fun rebuild(entries: List<ProviderEntry>)` — builds a new matcher from `entries` and atomically replaces the cached one; readers of `matcher()` never observe a half-built matcher.
- Consumes: existing `matcher()`, `index(entries)`, `lock`, `cached`.

- [ ] **Step 1: Write failing tests**

```kotlin
@Test fun rebuild_swapsInAMatcherForTheNewEntries() = runTest // build from [entry(1)]; rebuild(listOf(entry(2))); matcher().match(title(2)) finds entry(2), match(title(1)) empty
@Test fun rebuild_withoutAPriorBuild_stillYieldsTheNewMatcher() = runTest // call rebuild() first, then matcher() returns it
@Test fun matcher_duringRebuild_isNeverPartial() = runTest // with an old matcher already built, launch rebuild(newEntries) and a concurrent matcher(); the returned matcher resolves a known id fully (old or new), never throws / never a half-built index
```

- [ ] **Step 2: Run tests, verify they fail** — Run: `--tests "com.nickesh.streamapp.data.CatalogIndexTest"` — Expected: FAIL (`rebuild` unresolved).

- [ ] **Step 3: Implement**

```kotlin
suspend fun rebuild(entries: List<ProviderEntry>) {
    val fresh = index(entries)        // built OUTSIDE the lock, so readers keep the old matcher during the ~18s build
    lock.withLock { cached = fresh }  // fast atomic swap
}
```

- [ ] **Step 4: Run tests, verify pass** — Expected: PASS (all CatalogIndexTest green, including the existing sharing tests).

- [ ] **Step 5: Commit** (`feat: CatalogIndex.rebuild swaps in a fresh matcher atomically`)

---

### Task 3: RefreshViewModel (the coordinator) + RefreshState

**Files:**
- Create: `app/src/main/java/com/nickesh/streamapp/refresh/RefreshViewModel.kt`
- Test: `app/src/test/java/com/nickesh/streamapp/refresh/RefreshViewModelTest.kt`

**Interfaces:**
- Produces: `sealed interface RefreshState { object Idle; object Refreshing; data class Done(val at: Long); object Failed }`. `class RefreshViewModel(refreshCatalog: suspend () -> List<ProviderEntry>, rebuildIndex: suspend (List<ProviderEntry>) -> Unit, refreshLive: suspend () -> Unit, now: () -> Long = System::currentTimeMillis) : ViewModel()` exposing `val state: StateFlow<RefreshState>`, `val refreshed: SharedFlow<Unit>` (replay 0), and `fun refresh()`. Also a top-level `fun shouldRefreshOnResume(ageMs: Long?, thresholdMs: Long): Boolean = ageMs != null && ageMs >= thresholdMs`, and `const val PROACTIVE_THRESHOLD_MS = 23L * 60 * 60 * 1000`.
- Consumes: Tasks 1 & 2 via the injected lambdas (prod wires `catalog::refresh`, `index::rebuild`, the Live refresh).

- [ ] **Step 1: Write failing tests** (use `runTest`; inject lambdas backed by counters/flags; a `TestScope`-friendly VM — `viewModelScope` runs on the test dispatcher via `Dispatchers.setMain`)

```kotlin
@Test fun refresh_success_runsStepsInOrder_thenDone_andEmitsRefreshed() // order: refreshCatalog → rebuildIndex(itsResult) → refreshLive; state ends Done; refreshed emitted once
@Test fun refresh_isSingleFlight() // gate refreshCatalog; call refresh() 3x while running; refreshCatalog invoked once
@Test fun refresh_catalogFailure_endsFailed_andDoesNotRebuild() // refreshCatalog throws IOException; rebuildIndex never called; state Failed; refreshed not emitted
@Test fun refresh_liveFailure_stillEndsDone() // refreshLive throws; catalog+index succeeded; state Done (Live failure logged, not fatal)
@Test fun refresh_cancellation_isNotMarkedFailed() // refreshCatalog throws CancellationException → rethrown (job cancelled), state not Failed
@Test fun shouldRefreshOnResume_nullAge_false_andAtOrOverThreshold_true()
```

- [ ] **Step 2: Run tests, verify they fail** — Run: `--tests "com.nickesh.streamapp.refresh.RefreshViewModelTest"` — Expected: FAIL (class unresolved).

- [ ] **Step 3: Implement** — single-flight on `state is Refreshing` (and/or a tracked `Job`); `viewModelScope.launch { try { val e = refreshCatalog(); rebuildIndex(e); runCatching { refreshLive() }.onFailure { logClassOnly(it) }; _refreshed.emit(Unit); _state.value = Done(now()) } catch (c: CancellationException) { throw c } catch (e: Exception) { logClassOnly(e); _state.value = Failed } }`, setting `_state.value = Refreshing` before launch. Log only `e::class.simpleName`.

- [ ] **Step 4: Run tests, verify pass** — Expected: PASS.

- [ ] **Step 5: Commit** (`feat: RefreshViewModel coordinates a single-flight background library refresh`)

---

### Task 4: Settings "Library" section + remove the button from the credentials row

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/ui/settings/SettingsScreen.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/ui/settings/CredentialForm.kt`
- Create or modify: `app/src/main/java/com/nickesh/streamapp/ui/settings/SettingsLogic.kt` (add the two pure label/enabled fns)
- Test: `app/src/test/java/com/nickesh/streamapp/ui/settings/SettingsLogicTest.kt`

**Interfaces:**
- Consumes: `RefreshState` (Task 3).
- Produces: `fun updateLibraryLabel(state: RefreshState): String` (= "Refreshing…" when `Refreshing`, else "Update library"). `SettingsScreen(..., refreshState: RefreshState, onUpdateLibrary: () -> Unit)` replacing the old `onRefreshAll`. `CredentialForm` loses its `onRefreshAll` parameter and the "Refresh all content" pill.
- NOTE (pre-flight ruling): `PillButton` has no `enabled` param — do NOT add one. The coordinator is single-flight, so a tap while refreshing is a harmless no-op; only the label changes.

- [ ] **Step 1: Write failing tests**

```kotlin
@Test fun updateLibraryLabel_followsState() // Idle→"Update library"; Refreshing→"Refreshing…"; Done→"Update library"; Failed→"Update library"
```

- [ ] **Step 2: Run tests, verify fail** — Run: `--tests "com.nickesh.streamapp.ui.settings.SettingsLogicTest"` — Expected: FAIL (fn unresolved).

- [ ] **Step 3: Implement** — add the pure `updateLibraryLabel` fn. In `SettingsScreen` add a `LibrarySection` composable below `LiveRegions` (or above it): `Section("Library")` + a `Text` ("Fetches the latest movies, series and channels from your provider. Your watch history and favourites are kept.", `Tokens.TextSecondary`) + a `PillButton(updateLibraryLabel(refreshState), onClick = onUpdateLibrary)` (no `enabled` — single-flight coordinator makes a mid-refresh tap a no-op). Change `SettingsScreen` signature to take `refreshState` + `onUpdateLibrary`, drop `onRefreshAll`. In `CredentialForm` delete the `onRefreshAll` param (and its KDoc lines) and the `onRefreshAll?.let { PillButton("Refresh all content", …) }` line.

- [ ] **Step 4: Keep the tree compiling + run tests** — In this task also update MainActivity's single `SettingsScreen(...)` call to the new signature with a TEMPORARY placeholder: `refreshState = RefreshState.Idle, onUpdateLibrary = {}` (and drop `onRefreshAll = ::refreshAllContent`). `refreshAllContent()` stays defined for now (Task 5 replaces its body and the placeholder with the real `refreshVm`). Run `--tests "…SettingsLogicTest"` (PASS) and `:app:assembleDebug` (compiles). This keeps every commit green; Task 5 swaps the placeholder for the real coordinator wiring.

- [ ] **Step 5: Commit** (`feat: move library refresh into its own Settings section as "Update library"`)

---

### Task 5: Wire the coordinator in MainActivity — triggers, chip, toasts, in-place nudge

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/home/HomeScreen.kt` and `app/src/main/java/com/nickesh/streamapp/services/CategoryScreen.kt` (collect the in-place nudge) — adjust the actual file names if different.
- Test: covered by Tasks 1/3's pure fns; this task is integration + Compose chrome, verified by `assembleDebug` + the on-TV cold test.

**Interfaces:**
- Consumes: `RefreshViewModel`, `RefreshState`, `shouldRefreshOnResume`, `PROACTIVE_THRESHOLD_MS` (Task 3); `ProviderCatalog.ageMs()` (Task 1); `catalogIndex.rebuild` (Task 2); `services::refresh` / `HomeViewModel` existing refresh; Live `refreshCategories()`/`invalidateChannels()`.

- [ ] **Step 1: Create the coordinator VM**, retained like `home`: `private val refreshVm: RefreshViewModel by viewModels { viewModelFactory { initializer { val cat = catalog; val idx = catalogIndex; val live = liveCatalog; RefreshViewModel(refreshCatalog = { cat.refresh() }, rebuildIndex = { idx.rebuild(it) }, refreshLive = { live.refreshCategories(); live.invalidateChannels() }) } } }`. (Locals so the retained VM doesn't capture the Activity.)

- [ ] **Step 2: Replace `refreshAllContent()`** — delete the `viewModelStore.clear()` + `clearContentCaches(...)` + `recreate()` body; it becomes `refreshVm.refresh()`. The start toast ("Updating your library…") fires here.

- [ ] **Step 3: Wire Settings** — `Screen.Settings -> SettingsScreen(http, regions=…, onSelect=…, refreshState = refreshVm.state.collectAsStateWithLifecycle().value, onUpdateLibrary = { refreshVm.refresh() })`.

- [ ] **Step 4: Finish toasts + chip** — in `Screens()` (or `Root`), `val refreshState by refreshVm.state.collectAsStateWithLifecycle()`; a `LaunchedEffect` keyed on `refreshState` shows a Toast on transition to `Done` ("Library updated") and `Failed` ("Couldn't update — still using your saved library"); render a small "Refreshing…" pill near `TopMenu` while `refreshState is Refreshing` (reuse `Tokens`/pill styling).

- [ ] **Step 5: Resume-time trigger** — on start/resume (a `LaunchedEffect(Unit)` at the Screens root, or `onResume`): `lifecycleScope.launch { if (shouldRefreshOnResume(catalog.ageMs(), PROACTIVE_THRESHOLD_MS)) refreshVm.refresh() }`. First run (no cache → ageMs null) does not trigger; the normal first load still shows the loader.

- [ ] **Step 6: In-place nudge** — pass `refreshVm.refreshed` (as `SharedFlow<Unit>`) into `HomeScreen` and `CategoryScreen`; each `LaunchedEffect` collects it and calls its own `vm.refresh()` so the visible screen swaps the fresh content in with focus kept. Off-screen sections update on their next visit via the existing BrowseCache stale-while-revalidate.

- [ ] **Step 7: Build + unit tests** — `env JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest :app:assembleDebug` — Expected: all green, APK built.

- [ ] **Step 8: Commit** (`feat: run library refresh in the background with a status chip and toasts`)

---

### Final: on-TV cold verification (after the whole-branch review)

Not a code task — the acceptance gate. Install the debug APK on the Chromecast (`10.0.0.3:39183`, keep data) and verify:
1. Tap **Settings → Update library**: a "Refreshing…" chip/toast appears, the TV stays fully usable (navigate Home/Movies/Series, play a title) while it runs, and a "Library updated" toast lands when done.
2. Clear the catalog cache (simulating a >24 h launch), relaunch: the app serves instantly from whatever cache exists / loads, and refreshes behind without a blocking spinner where a cache was present.
3. Confirm watch progress, favourites and recents survive a refresh.
Capture `top -H` to confirm a single index build (no storm), and screenshots of the chip + updated content.
