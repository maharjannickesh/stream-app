# Refresh polish, Countries drill-down, AI-button removal + adult filter — Design

**Date:** 2026-12-29
**Branch:** `browse-freshness` (folds in before the merge to `home-screen`)
**Builds on:** the background-library-refresh feature (`2026-12-29-background-library-refresh-design.md`, tip `e3f71a1`).

## Intent / why

Three refinements the user asked for after seeing the background-refresh feature on the TV:

1. The per-section refresh button (next to the Movies/Series search magnifier) is now redundant — content refreshes on launch, around 23h, and via the master **Update library** — so remove it and declutter.
2. The Live TV **Countries** list (~75 provider region tiles) is too long to navigate by remote. Turn it into a **Continent → Country** drill-down.
3. The manual-refresh completion notice should feel like a system alert, not a bottom toast: a **corner pill** in the top-right (below the AI/Settings buttons) with a **green** border + chime on success, **red** border on failure. The automatic/background path stays silent.
4. Remove the **AI** button from the top nav (it's an unused placeholder).
5. Add an **adult-content filter**, modeled on StreamEverything, that hides adult categories/channels by default and is toggled by a **secret search phrase** — never a visible Settings control.
6. Publish in-progress titles to the TV's system **Continue Watching** row (Android TV WatchNext), so they appear on the Google TV home alongside other apps and resume on selection.

**Non-goals:** no change to the background-refresh engine (ProviderCatalog / CatalogIndex / RefreshViewModel) beyond consuming its existing signals; the auto/proactive refresh stays silent (no chime, no pill); no change to Live playback or the Settings region picker; no adult-filter PIN, no persisted unlock state, and no Settings UI for the filter (all deliberately excluded).

## Approaches considered

- **(2) Countries structure:** (a) flat Countries page in a submenu — simplest, but 75 items is still a long D-pad scroll; (b) **Continent → Country drill-down** — ~75 tiles become ~7 continents, each a short country list. **Chosen: (b)**, per the user.
- **(3) Done notice:** (a) keep bottom toasts; (b) **a Compose overlay pill in the top-right with color-coded border + a chime** — richer, consistent with the top-left "Refreshing…" chip, and alerts the user even if they glance away. **Chosen: (b)**, per the user.

## Part 1 — Remove the per-section refresh button

- Delete the refresh control from the Movies/Series category header: `services/RefreshControl.kt` and its use in `services/CategoryScreen.kt` (the button beside the search magnifier). The magnifier/inline-search stays untouched.
- Remove any now-dead wiring: the `onRefresh`/refresh callback the screen passed to the control, and — only if nothing else uses it — the `CategoryViewModel.refresh()` *user-button* path. **Keep** `CategoryViewModel.refreshLibrary(generation)` (the silent nudge the coordinator drives) and all background/stale-while-revalidate behavior.
- Focus: removing the control must not strand D-pad focus — the header row (search magnifier) still receives focus; verify the up/down neighbors still resolve.
- Builder's call: if `CategoryViewModel.refresh()` + its "Updated / No changes" toast become unused after the button is gone, delete them too; if still referenced, leave them.

## Part 2 — Countries → Continent → Country

Current: Live landing's **Countries** entry → `Screen.LiveCountries` → `CountriesScreen(regions: List<Region>)` (7-col grid of `CountryTile`) → `onOpen(region.code)` → `Screen.LiveCountry(region)`.

New: insert a continent layer in front of the country grid.

- **Continent mapping (new, static):** a `region.code → Continent` map plus a `Continent` enum, in a new `data/Continents.kt` (or alongside `LiveNaming`/`RegionNames`). Continents: **Africa, Americas, Asia, Europe, Middle East, Oceania** (Middle East broken out from Asia because IPTV users expect it), plus **Other** for provider groupings that aren't a single country or don't map (e.g. ex-Yugoslavia / Scandinavia / mislabeled codes). This is a my-call default the user can reshuffle after seeing it on the TV. `Continent` carries a display name and a representative emoji (a globe/region glyph; countries keep their own flags).
- **Navigation:**
  - Repurpose `Screen.LiveCountries` to mean **the continents screen** (the "Countries" entry now lands here).
  - Add `data class LiveContinent(val continent: String) : Screen` (the country grid for one continent). Add it to `sectionOf(...) -> MenuItem.LIVE_TV`.
  - `Navigator`: `openCountries()` still pushes `LiveCountries` (now continents); add `openContinent(name)` → push `LiveContinent`. `openCountry(code)` unchanged.
- **Screens:**
  - New `ContinentsScreen(continents, onOpen, onBack)` — reuses `LivePage` + `LiveGrid` (same shell as `CountriesScreen`), a `ContinentTile` showing the continent name + a country count (e.g. "12 countries"). Only continents that actually have ≥1 region are shown, in a fixed sensible order.
  - Reuse the existing `CountriesScreen` for a continent's countries: feed it the **regions filtered to that continent**. Its title changes from "Countries" to the continent name (parameterize `TITLE`). Country → `Screen.LiveCountry` as today.
  - A continent with exactly one country may open that country directly (builder's call; otherwise show the one-tile grid).
- **ViewModel:** the regions already load via a `LiveLoadViewModel<List<Region>>`. Group them into continents for the continents screen; filter by continent for the country screen. Keep the existing loading/failed/retry affordances (`CountriesPage` pattern) for both levels.
- **Back:** Country → continent → continents → Live landing, each one `pop()`.

## Part 3 — Completion pill (top-right) + chime; drop bottom toasts

- **Keep** the top-left "Refreshing…" chip (`MainActivity` ~line 411), both paths, unchanged.
- **Replace** `RefreshToasts()` (the `Toast` driven by `manualOutcome`): no more bottom toasts. `ManualOutcome.Started` shows **nothing** (the chip + the button's "Refreshing…" label already signal the start).
- **New overlay** in `Screens()`'s root `Box`, aligned `TopEnd`, below the AI/Settings buttons: a `RefreshDonePill` that observes `manualOutcome`:
  - `Done` → a pill with a **green** border (a success token, e.g. `#39D6B0`/a green derived from the teal accent) reading **"Library updated"**, held ~3s then fades out.
  - `Failed` → a pill with a **red/reddish** border reading **"Couldn't update — still using your saved library"**, held ~3–4s then fades.
  - Reuses the existing pill/`RefreshToast` styling (glass + ring) with a colored border; respects reduce-motion (snap instead of fade).
- **Chime:** play a short sound on completion — a pleasant two-note chime on `Done`, a softer low tone on `Failed` — via `SoundPool` (or `MediaPlayer`) from a small bundled asset in `res/raw/` (e.g. `refresh_done` / `refresh_failed`). Only on `manualOutcome` events, so the **silent auto path never chimes**. Keep it brief and not startling; respect the device being muted (standard media volume).
- Because both the pill and the chime are driven by `manualOutcome` (which only fires for a manual `refresh(manual=true)`), the automatic resume/23h refresh stays fully silent with no code branch needed.

## Part 4 — Remove the AI button

- `home/TopMenu.kt`: drop `AI` from `enum class MenuItem { HOME, MOVIES, SERIES, LIVE_TV, AI, SETTINGS }` and remove the AI pill (the `"AI"` entry, ~lines 147–151). The right side then holds only the Settings gear.
- `nav/Navigator.kt`: `selectSection` no longer needs the AI → `Screen.Placeholder(item)` path. If `Screen.Placeholder` / `ui/PlaceholderScreen.kt` have no remaining users once AI is gone (Live TV is now a real section, not a placeholder), delete them as dead code; if anything still references them, leave them.
- Make sure the completion pill's top-right position (Part 3) still reads right with only the Settings gear beside it.

## Part 5 — Adult-content filter (secret-phrase gated)

Mirrors StreamEverything's `com.nirajgtm.xtreamtv.data.AdultFilter`. **Adult content is hidden by default and on every launch** (the unlock is in-memory and session-only — "re-hide on restart").

- **Detection — new `data/AdultFilter.kt`:** `fun isAdult(name: String): Boolean`, matching the category/channel **name** case-insensitively against the two keyword regexes below plus the region-prefix pattern. Use these verbatim (copied from the source app so behavior matches):
  - General: `(^|[^a-z])(sex|sexy|sexo|sesso|seks|sexe|porn|adult|erotic|erotik|erotique|nude|nudist|naked|topless|stripper|striptease|strip\s*club|fetish|kink|taboo|voyeur|swinger|orgy|orgasm|escort|hooker|boobs|tits|pussy|horny|onlyfans|18\+|21\+|hardcore|playboy|penthouse|hustler)([^a-z]|$)`
  - Explicit: `(^|[^a-z])(xxx|pr0n|hentai|creampie|blowjob|cumshot|handjob|gangbang|bukkake|deepthroat|fisting|footjob|titjob|rimjob|squirting|brazzers|dorcel|evilangel|bangbros|naughty\s*america|realitykings|mofos|twistys|sextreme|dogfart|pornhub|xhamster|redtube|youporn|hustler\s*tv|playboy\s*tv|penthouse\s*tv|vivid\s*tv|private\s*tv|redlight|camgirl|chaturbate|camsoda|hardcore\s*(sex|porn)|softcore|porno|anal\s|anal$|bdsm|bondage\s*porn|fetish\s*(porn|model))([^a-z]|$)`
  - Region-prefix: `^[A-Za-z0-9+\-]{1,6}\s*-\s*xxx\b`
  - Accept that this over-filters a few benign names containing "adult"/"escort" (e.g. "adult life skills") — the source app does the same; matching its behavior is the goal.
- **Gate — new `data/AdultGate.kt` (singleton):** `val unlocked: StateFlow<Boolean>` default `false`; `fun reveal()` / `fun hide()`. In-memory only — it is never persisted, so a fresh process always starts hidden. No Config/EncryptedSharedPreferences entry, no Settings UI.
- **Secret toggle in search:** a shared `fun AdultFilter.matchPhrase(query: String): Toggle?` — normalize (trim + lowercase) and compare to the two phrases:
  - `"i love boobies"` → reveal
  - `"i hate boobies"` → hide
  - anything else → `null`.
  Call it at the **submit** of the search surfaces (Live TV search, and Movies/Series inline search) **before** running a normal search. On a match: flip the gate, give a **brief, discreet** confirmation (neutral wording, e.g. a short toast — never echo the phrase or the word "adult" prominently on screen), clear/close the search, and do **not** run the query. The phrases appear nowhere in the UI.
- **Where the filter applies — Live TV only** (the only place provider categories/channels are browsed directly by name; Movies/Series are TMDB-driven and can't surface provider adult content). When `unlocked == false`, exclude any region/category/channel whose name `isAdult`, across: the Live landing content sections, the continents/countries screens and their counts (Part 2), country pages, and Live search results. When `unlocked == true`, include them.
- **Live toggle without restart:** flipping the gate updates the currently visible Live content within the session — the Live content/section/country/search view-models observe `AdultGate.unlocked` (e.g. `combine` content with the gate, filtering the already-cached lists) so no re-fetch or restart is needed. Counts on continent/country tiles reflect the filtered set.
- **Secret-safety:** `AdultFilter` holds only regex constants and `AdultGate` only a boolean; nothing here logs, persists, or transmits anything.

## Part 6 — Publish to the TV's Continue Watching row (Android TV WatchNext)

Surfaces the same in-progress titles the in-app Continue Watching row already tracks (`ResumeStore`) onto the Google TV home "Continue watching" row, via the system `WatchNextPrograms` provider — the cross-app row the user described.

- **Dependency:** add `androidx.tvprovider:tvprovider` (gives `TvContractCompat` + `WatchNextProgram`). Verify the exact coordinate/version against the project's version catalog.
- **Manifest:** add `com.android.providers.tv.permission.WRITE_EPG_DATA` (and `READ_EPG_DATA`), and a second intent-filter on `MainActivity` for a resume deep-link — a custom scheme such as `streamapp://resume?key=<key>` (`VIEW` + `DEFAULT` + `BROWSABLE`). The LEANBACK launcher filter stays.
- **New `watchnext/WatchNextPublisher.kt`** (Context-backed, uses `ContentResolver`):
  - `fun publish(item: ResumeItem, positionMs: Long, durationMs: Long)` — insert or update (de-duped by `internalProviderId == item.key`) a `WatchNextProgram` of type `WATCH_NEXT_TYPE_CONTINUE`: title, poster (the stored `tmdb:`-image expanded to its full TMDB URL via the existing `expandImage`; skip the poster if none), `lastPlaybackPositionMillis = positionMs`, `durationMillis = durationMs` (omit if unknown), `lastEngagementTimeUtcMillis = now`, and `intentUri = streamapp://resume?key=<key>`.
  - `fun remove(key: String)` — delete the row whose `internalProviderId == key`.
  - `fun sync(current: List<ResumeItem>)` — optional reconcile on launch: drop rows whose key is no longer in `ResumeStore`.
  - All provider I/O off the main thread; any failure is caught and logged as `e::class.simpleName` only (the provider may be absent on non-TV devices).
- **Hook points (no new 5-second cost):** publish/update WatchNext on **player exit** with the final position (not on every ~5s tick that `ResumeStore.upsert` already handles), and call `remove(key)` wherever the finish path (≥0.95) calls `ResumeStore.remove`. `PlayerScreen` already has the position, duration, `ResumeItem`, and a `LocalContext`.
- **Deep-link resume:** `MainActivity` handles the resume intent on create and `onNewIntent` — parse `key`, `ResumeStore.find(key)`, and start playback through the **existing** resume play path (`xtream.resumeUrl(kind, streamId, container)`), seeking to the saved position. If the key isn't found (already finished/cleared), just open Home. The intent carries only the `key`; the stream URL is rebuilt at play time.
- **Secret-safety:** the WatchNextProgram and the deep-link carry only title/poster/ids/position — never the provider host, username, password, or stream URL. Poster is a TMDB URL, never a provider URL.
- **On-TV verify:** play a title, exit → it appears in the Google TV home "Continue watching" row; selecting it opens xStream and resumes at the saved spot; finishing it (or clearing it in-app) removes the system card.

## What's left to the builder

- Exact continent assignments for each provider region code (seed a best-effort map; "Other" catches the rest — **audit against actual category content, not guessed**, per the AR=Argentina lesson).
- The bundled chime assets (short, pleasant; a generated soft two-note tone is fine) and the success/failure color tokens.
- Whether a single-country continent opens the country directly.
- Whether `CategoryViewModel.refresh()` + its toast are now dead and should be removed.
- Whether `Screen.Placeholder` / `PlaceholderScreen.kt` are dead once the AI button is gone, and should be removed.
- Exact wording and surface of the discreet adult-toggle confirmation (keep it neutral and un-obvious to onlookers).
- Whether the adult phrase is recognized in every search box or only Live TV search (prefer every box for consistency; the visible effect is in Live TV either way).

## Constraints (unchanged)

- Secret-safety: nothing new logs/persists provider host/user/pass/stream URLs; the pill/chime and the adult filter carry no provider data.
- No user data touched: watch progress / favourites / recents remain untouched by any path here.
- Reduce-motion honored for the new pill animation.
- Adult filter: hidden by default and on every launch (in-memory, never persisted); no Settings UI; no PIN.
- On-TV re-verify before merge: remove-button focus, continent→country→channels navigation + Back, the green/red pill + chime on a real manual refresh, and the adult phrases hiding/revealing Live categories (then gone again after a restart).
