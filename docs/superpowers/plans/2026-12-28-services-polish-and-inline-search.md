# Services Polish & Inline Search Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax.

**Goal:** Polish the Movies/Series browse screens and replace the separate Search screen with an in-place, animated search that expands from a magnifier icon, with a clear button and voice input.

**Architecture:** Four changes on top of the shipped Movies/Series/Search feature. (1) Rails cap at 10. (2) See-all back button vertically centered. (3) The Movies/Series hero renders full-bleed behind the nav like Home (no black top). (4) The per-section Search becomes an in-screen mode of the category screen: a magnifier-only icon under the active pill expands (animated) into a search bar with a clear ✕ and a 🎤 mic (Android system voice via `RecognizerIntent`); results replace the hero+rails in place; Back collapses it. The separate `Screen.Search`/`SearchScreen` go away; `SearchViewModel` is reused inside `CategoryScreen`.

**Tech Stack:** Kotlin 2.2.10, JDK 21, Jetpack Compose for TV, Media3, Coil, coroutines. Build: `caffeinate -dimsu env JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest :app:assembleDebug`.

**Spec:** the approved mockup `/private/tmp/claude-502/s/913860394726/scratchpad/mockup-services-v2.html` (Frame 1 full-bleed hero + magnifier + 10 rails; Frame 2 animated expand + clear ✕ + mic; Frame 3 voice listening). The user approved it.

## Global Constraints (binding; unchanged from the shipped feature)

- **Secret-safety:** never log/print/commit the Xtream password, any API key, or any provider/stream URL; no thrown exception's message reaches a log or the UI (failures show hardcoded copy). The search/genre paths throw on error — keep showing generic copy.
- **Weak Chromecast:** NO live backdrop blur anywhere (faux-glass only, `Modifier.glass`); NO amber `0xFFFFB020`; Outfit inherited (never set a font family). Animations must be cheap (a width/alpha tween, not a blur).
- **Playable-only:** every rendered title is a `PlayableTitle`.
- **No analytics/telemetry/location.**
- **Voice uses the system recognizer** (`RecognizerIntent.ACTION_RECOGNIZE_SPEECH`) launched for a result — it does NOT require the `RECORD_AUDIO` permission (keep that permission out). Handle "no recognizer present" gracefully.
- Stage only named files for git; NEVER `git add -A`/`git add <dir>`. Commit trailers:
  `Co-Authored-By: Claude Opus 4.8 <noreply@anthropic.com>` then `Claude-Session: https://claude.ai/code/session_01QuJFAaJ6DKaQ2GxtrtgyLF`.

## Review Focus

- The full-bleed hero must not leave the first rail/row showing through behind the translucent nav, and the See-all affordance's focus glow must not clip at the new top edge.
- Entering/leaving search must not strand D-pad focus (collapsing restores focus to the magnifier; expanding focuses the field).
- A newer query must never be overwritten by an older in-flight one (SearchViewModel already guards this — keep it intact when driven from the new host).
- Voice: no recognizer installed, or the user cancels the dialog, must be a no-op, not a crash.
- Removing `Screen.Search` must leave no dangling reference (Navigator, sectionOf, stateKey, MainActivity, TopMenu).

---

### Task 1: Cap genre rails at 10

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/data/ServicesRepository.kt`
- Test: `app/src/test/java/com/nickesh/streamapp/data/ServicesRepositoryTest.kt`

**Steps:**
- [ ] **Step 1:** Change the per-rail cap from 18 to **10** in `categoryHome` (the rail `take(N)` and the "pull pages until ≥ N matched or !hasMore" threshold both become 10). Hero cap stays 6. Do not change `genrePage`/`search`/the See-all grid (those stay paged).
- [ ] **Step 2:** Update/extend the test that asserts the rail cap so it pins **10** (a rail with 20 matchable titles yields exactly 10).
- [ ] **Step 3:** Run the suite; green.
- [ ] **Step 4:** Commit (ServicesRepository.kt + its test).

---

### Task 2: Center the See-all back button

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/services/GenreGridScreen.kt`

**Steps:**
- [ ] **Step 1:** In the grid header row (the ‹ back affordance + the genre name), make the Row use `verticalAlignment = Alignment.CenterVertically` (and/or fix the back control's internal padding/size) so the ‹ is vertically centered with the genre title text. Read the current header; the back glyph currently sits above the title baseline.
- [ ] **Step 2:** Build (`assembleDebug`) + run tests; green. (Visual centering is verified on the TV in the final pass.)
- [ ] **Step 3:** Commit (GenreGridScreen.kt).

---

### Task 3: Full-bleed hero on the category screen

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/services/CategoryScreen.kt`

**Interfaces/Context:**
- Mirror `home/HomeScreen.kt`'s layering: the hero `Slideshow` renders from the very top (y=0) and fills ~2/3 height; the nav (`TopMenu`) and the magnifier overlay ON TOP of it; the genre rails scroll in a column that begins below the hero. Read HomeScreen to copy the exact structure (the Box/overlay order, the scrim/gradient that keeps rows legible under the nav, the scroll offset).

**Steps:**
- [ ] **Step 1:** Remove the `ContentTop` (≈196dp) padding that currently boxes the hero below the nav. Render the hero `Slideshow` full-bleed from the top like Home; overlay `TopMenu` + the magnifier; start the rails column below the hero with the same scroll behavior Home uses. Keep the Loading skeleton and Failed/Retry states padded below the nav (they have no hero to bleed).
- [ ] **Step 2:** Ensure a scrim/gradient behind the nav so no rail shows through, and that the focused "See all" glow is not clipped at the top edge.
- [ ] **Step 3:** Build + tests green.
- [ ] **Step 4:** Commit (CategoryScreen.kt).

---

### Task 4: Inline animated search (magnifier → bar, clear ✕, voice mic)

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/services/CategoryScreen.kt` (host the search mode)
- Modify: `app/src/main/java/com/nickesh/streamapp/home/TopMenu.kt` (remove the chip + `onSearch`)
- Modify: `app/src/main/java/com/nickesh/streamapp/nav/Navigator.kt` (remove `Screen.Search`, `openSearch`, its `sectionOf` case)
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (drop the Search dispatch + `search` push lambda + `stateKey` search case; pass a `SearchViewModel` into `CategoryScreen` via the existing `searchViewModel(kind)` helper)
- Delete: `app/src/main/java/com/nickesh/streamapp/services/SearchScreen.kt` (its UI moves into CategoryScreen)
- Modify: `app/src/main/AndroidManifest.xml` (add a `<queries>` entry for `android.speech.action.RECOGNIZE_SPEECH` so the recognizer is reachable on API 30+; do NOT add `RECORD_AUDIO`)
- Keep: `app/src/main/java/com/nickesh/streamapp/services/SearchViewModel.kt` (reused; its tests stay)

**Interfaces/Context:**
- Reuse `SearchViewModel` as the search engine: `state: StateFlow<SearchState(query, results, loading, atEnd, failed)>`, `onQuery(text)`, `loadMore()`, `retry()`. Do NOT change its logic (debounce + job-cancel verified correct).
- `CategoryScreen` gains a `searchVm: SearchViewModel` parameter (constructed in MainActivity via `searchViewModel(top.kind)`), and local `var searchActive`.
- Reuse `PosterCard` for the results grid; reuse the TV text-field pattern from `ui/settings/CredentialForm.kt` for the IME field.

**Steps:**
- [ ] **Step 1 (collapsed affordance):** In `CategoryScreen`, render a **magnifier-only** icon (no "Search" text) under the active pill — same anchor the old TopMenu chip used, only shown for the category screen. Focusable, reachable by D-pad DOWN from the nav (wire via `TopMenu`'s `onDown`), UP returns to the nav. OK sets `searchActive = true`.
- [ ] **Step 2 (animated expand):** When `searchActive`, animate the magnifier into a search **bar** (`animateDpAsState`/`AnimatedVisibility`, width grow + content fade, ~250ms, cheap tween — no blur) and cross-fade the hero+rails out / the results in. The bar: leading magnifier, a focused IME `BasicTextField`/`TextField` bound to `searchVm.onQuery`, a trailing **✕ clear** (shown only when `query` is non-blank) that clears the query and refocuses the field, and a trailing **🎤 mic**. On collapse, clear the query (`onQuery("")`) so reopening is fresh and focus returns to the magnifier.
- [ ] **Step 3 (results):** Render `searchVm.state.results` as a poster grid (reuse `PosterCard` + the same paged grid behavior as `GenreGridScreen`: `loadMore` near the end, de-dup, trailing loader). States: blank query → "Type a title to search."; non-blank + empty + not loading → "No results"; `failed` → generic message + focusable Retry (`searchVm.retry()`); never a blank focusable void.
- [ ] **Step 4 (voice):** Add a `rememberLauncherForActivityResult(StartActivityForResult())` whose callback reads `RecognizerIntent.EXTRA_RESULTS` first item and calls `searchVm.onQuery(it)`. The mic button launches `Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)` with `EXTRA_LANGUAGE_MODEL = LANGUAGE_MODEL_FREE_FORM` and a prompt. Wrap in try/catch for `ActivityNotFoundException` (no recognizer → no-op). No `RECORD_AUDIO`.
- [ ] **Step 5 (Back):** When `searchActive`, Back collapses search (sets `searchActive=false`, clears query, refocuses magnifier) and is consumed BEFORE the screen's normal Back (which goes to Home). When not searching, Back behaves as before.
- [ ] **Step 6 (remove the separate screen):** Delete `SearchScreen.kt`; remove `Screen.Search`, `Navigator.openSearch`, the `sectionOf` Search case, the `stateKey` search case, the MainActivity `Screen.Search` dispatch and the `search`-push lambda, and `TopMenu`'s chip + `onSearch` param (TopMenu returns to nav pills + AI/gear only; Home unaffected). Pass `searchViewModel(top.kind)` into `CategoryScreen` instead. Keep `SearchViewModel.kt` and its tests.
- [ ] **Step 7:** `<queries>` entry in AndroidManifest for the recognizer.
- [ ] **Step 8:** Build + full test suite green (SearchViewModel/Navigator tests updated for the removed screen as needed).
- [ ] **Step 9:** Commit the modified files + the deletion (stage each named path; never `git add -A`).
