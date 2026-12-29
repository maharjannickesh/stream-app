# Browse freshness, on-demand refresh, loader & rename — Design

**Date:** 2026-12-29
**Branch:** off `home-screen` (local repo, no remote)
**Package stays:** `com.nickesh.streamapp` (display name only changes)

## Intent / why

Opening **Movies** and **Series** is slow: the page shows nothing until the hero **and all ten
genre rails** have finished (one slow rail blocks everything), the first visit per launch also
builds the catalog matcher by indexing tens of thousands of provider entries, and nothing is
cached — so every cold launch pays the whole cost again. Separately, when a Live TV channel has no
backdrop the hero falls to flat black and reads as broken, and there is no way to force fresh data
when you know the server has something new (e.g. a PPV channel added minutes before an event).

This work makes the browse sections **paint instantly and fill in progressively**, adds an
**on-demand refresh** for the time-sensitive cases, replaces the skeleton/spinner cold-load with a
**distinctive loader**, gives the Live TV hero a **green/blue gradient floor**, and **renames the
app to “xStream.”**

## Goals

1. Movies/Series **instant-paint from a 24h disk cache**, then silently background-refresh — no
   cold-start wait on repeat launches (mirrors the existing Home instant-paint).
2. On a true cold run (no cache), the page **fills in progressively** — hero first, then each rail
   as it resolves — instead of all-or-nothing.
3. A **distinctive loader** (orbiting dots, teal→blue) replaces the skeleton + circular spinner on
   the cold-load states of Home, Movies, Series, and the Live TV landing. Shown only when there is
   nothing to paint yet.
4. An **inline refresh control** (next to search, under the active pill) on Movies, Series and Live
   TV that forces a fresh pull of **only that section**, in place, with clear feedback.
5. Live TV also **background-refreshes on open** (stale-while-revalidate), so a newly-added
   channel surfaces within a visit rather than waiting up to 24h.
6. The Live TV hero’s **plain floor becomes a teal→blue gradient** instead of flat black.
7. A **“Refresh all content”** action in Settings re-pulls everything from scratch.
8. The app is **renamed “xStream”** (display name / launcher label).

## Non-goals

- No new content sources, no change to what counts as playable or to the matcher’s logic.
- The hybrid Live hero order (EPG backdrop → TMDB → logo → plain) is **unchanged**; only the
  *plain* floor gets the gradient.
- No rework of search, the player, Continue Watching, or the title page.
- Not changing `applicationId`/package (rename is display-only).
- Images stay lazily loaded by Coil — we are **not** decoupling image-from-text (already decoupled).

## Anti-goals (must not happen)

- Refresh must **never blank the screen** — current content stays up while it refetches.
- A content refresh must **not** wipe Continue Watching, favorites, or recents.
- First paint must **not** block on image bytes or on the slowest rail.
- No live blur anywhere (weak TV GPU) — faux-glass/gradient fills only.
- No provider host, username, password, or stream URL is ever persisted or logged; logs carry only
  `e::class.simpleName`. (Secret-safety is the standing #1 constraint.)

## Global constraints

- Kotlin 2.2.10, JDK 21 (`JAVA_HOME=$(/usr/libexec/java_home -v 21)`), Compose for TV, Media3,
  Coil, kotlinx.serialization. Build: `./gradlew :app:testDebugUnitTest :app:assembleDebug`.
- All on-disk caches use the project idiom: atomic temp-file + rename, an age check, catch
  `IOException` then `IllegalArgumentException`, and the account-scoped generation guard where the
  cache belongs to an account.
- Design tokens (`ui/theme/Tokens.kt`): bg `#0A0C11`, surface `#12151C`, accent (frosted white)
  `#E8ECF2`, text `#F2F4F8`/secondary `#9AA3B2`, success `#8FD89F`. **New gradient tokens:**
  teal `#39D6B0`, blue `#4F8BF0` (used only in the Live hero gradient and the loader).
- Reduce-motion (system “remove animations” / `ANIMATOR_DURATION_SCALE == 0`) is respected
  everywhere the app already respects it — the loader and the refresh spinner included.
- TV D-pad: every new focusable (refresh icon, Settings row) must be reachable and must not trap or
  mis-route focus; confirm focus before any action in tests.

## Approaches considered

**Load speed.** (a) progressive emit **+** disk cache — *chosen*; (b) disk cache only — cold first
run still slow; (c) progressive only — no instant relaunch. Both levers together give instant
relaunch *and* a fast-filling first run.

**Refresh placement.** Option A (top-right utility cluster) vs **Option B (inline, under the active
pill, beside search)** vs Settings-only. Chose **B inline + a Settings global**. B is in-context and
fast for the time-sensitive Live/PPV case; Settings-only is too many steps when a channel should be
live *now*. (Mockups: `scratchpad/mockup-refresh-v1/v2`.)

**Loader.** A pulse-play / **B orbiting dots** / C equalizer / D arc → **B chosen.**
(`scratchpad/mockup-loader-v3`.)

**Gradient.** flat/gray vs **teal→blue** → **teal→blue chosen.**

## The design (decided parts)

### 1. `BrowseCache` — Movies/Series disk cache
New class mirroring `data/HomeCache.kt` exactly (temp-rename, age, catch IO then
IllegalArgument). One file **per kind**: `browse_movie.json`, `browse_series.json`. **Age 24h.**
Stores the section’s `CategoryHome`.
- `CategoryHome` and `GenreRail` get `@Serializable` (their members — `PlayableTitle`,
  `TitleSummary`, `ProviderEntry` — already are). **Secret-safe by construction:** `PlayableTitle`
  holds TMDB metadata + `ProviderEntry` (provider stream id + container to rebuild the play URL at
  tap), never a stream URL or password — the same family already cached in `home_content.json`.
- Builder re-checks: no field in the cached graph carries a URL with credentials.

### 2. `CategoryViewModel` — instant-paint + background refresh
Mirror `HomeViewModel.fetchHome()/refreshInBackground()/applyRefresh()`:
- On init: read `BrowseCache`. If present → emit `Ready(cached)` at once, then
  `refreshInBackground()`. If absent → progressive cold load (below).
- A successful, non-empty refresh **replaces** the on-screen content and **rewrites** the cache
  (fresh timestamp). A failed/empty refresh is ignored (what’s on screen still works).
- Cache is cleared on account rebuild alongside the others (see §7 / MainActivity).

### 3. Progressive cold load
`ServicesRepository` gains a progressive path for the no-cache case: emit the hero first, then each
genre rail **as it resolves**, instead of `rails.awaitAll()`. Shape: a
`fun categoryHomeStream(kind): Flow<CategoryHome>` that emits a growing `CategoryHome`
(hero, then hero+rail₁, …); empty rails still dropped; per-rail failures still tolerated. The VM
sets `Ready` on the first emission and updates it on each subsequent one. The existing
`suspend fun categoryHome` may remain for the background-refresh replace path (a single final
value) or be expressed as the stream’s terminal value — builder’s choice, as long as cold load
paints incrementally and background refresh swaps a complete result.
- The in-memory `cachedMatcher` behavior is unchanged except it must be **invalidatable** for a
  forced refresh (§4).

### 4. Inline refresh — Option B
In `CategoryScreen` and the Live landing, the search affordance becomes a **search + refresh pair**
under the active pill, centered within the pill’s width. Refresh:
- **Forces** a fresh pull of **only that section**, bypassing the 24h age:
  - Movies/Series: invalidate + re-fetch the provider catalog (new `ProviderCatalog.refresh()`
    that ignores age and rewrites), drop the cached matcher, re-fetch the TMDB lists, rebuild the
    section, rewrite its `BrowseCache`. *(The provider catalog is shared with the sibling section;
    refreshing one freshens that shared catalog for the other’s next open — nothing extra fetched.)*
  - Live TV: new `LiveCatalog.refresh()` path (ignore age, rewrite) for the categories + the
    landing’s shown channels; rebuild the landing. This closes the PPV new-channel gap on demand.
- Happens **in place** — current content stays, the refresh icon shows a brief spinner, then a
  glass toast: green **“Updated”** if the result differs from what’s on screen (compare the section’s
  title/channel id set), quiet **“No changes”** otherwise.
- When search **expands**, the refresh icon hides; collapsing brings it back. Must not steal focus
  off the magnifier on a reduce-motion (snap) collapse — reuse the Phase-4.1 `returningFromSearch`
  guard pattern.

### 5. Background refresh on open (Live TV)
The Live landing paints from the 24h `LiveCatalog` cache, then kicks a bounded background
revalidate on open (categories list + the content-section channels it shows), swapping new results
in live — stale-while-revalidate, even when the cache is under 24h. (Movies/Series already get
their background refresh via §2.) Bounded: never the full 928-category / 57k-channel sweep.

### 6. Loader — orbiting dots
New shared composable `ui/LoadingIndicator.kt`: four dots orbiting a center, tinted teal→blue,
with an optional “Loading your library…” caption in Outfit/secondary. Replaces `Skeleton()` /
the skeleton columns and any circular spinner on the **cold-load** (`Loading` with nothing cached)
states of Home, Movies, Series, and the Live landing. Under reduce-motion it renders static (no
rotation) — a calm dotted mark, not a frozen spinner. Shown only when there is no cached or partial
content to paint.

### 7. Settings — “Refresh all content”
A new Settings action that clears `provider_catalog.json`, `home_content.json`,
`browse_movie.json`, `browse_series.json`, and the `LiveCatalog` files, then re-pulls (reuse
`MainActivity.rebuild`’s clearing, extracted into a helper; this new action **keeps** `resume.json`,
favorites and recents). Gives a brief confirmation/toast. Placed in the ACCOUNT·IPTV section near
Test connection.

### 8. Live TV gradient hero
Replace the Live hero’s **plain** floor with a teal→blue gradient (tokens from §Global
constraints): a soft teal glow top-right, blue bottom-left, over the dark base — dark enough that
the LIVE dot, title, and EPG stay crisp. No change to the EPG/TMDB/logo tiers above it.

### 9. Rename → “xStream”
Change the **display name** only: `app/src/main/res/values/strings.xml` `app_name` →
`xStream`, plus any in-app wordmark text if one exists. `applicationId`/package
`com.nickesh.streamapp` is **unchanged** (renaming it would orphan installs and all cached data).
The launcher banner/label follows `app_name`.

## What’s left to the builder

- Exact Flow/StateFlow shape for progressive emission and how `Ready` grows (any idiomatic Compose
  approach that paints incrementally and swaps a complete background-refresh result).
- The orbiting-dots geometry/timing within the spec (teal→blue, reduce-motion static fallback).
- Toast/snackbar mechanism for “Updated / No changes” and the Settings confirmation (reuse whatever
  the app already has; otherwise a small glass overlay).
- Where exactly the refresh icon sits relative to the morphing search and how it hides on expand,
  as long as it reads as a pair under the pill and never fights focus.
- Unit tests per the project’s TDD norm: `BrowseCache` round-trip/age/secret-safety; VM
  instant-paint-then-refresh and forced-refresh; progressive emission ordering; “Updated vs No
  changes” decision; `ProviderCatalog.refresh()` / `LiveCatalog.refresh()` age-bypass + generation
  guard; rename string.

## Review focus (inputs the tasks must each pin)

- A corrupt/half-written `browse_*.json` → treated as no cache, never a crash (catch IO then
  IllegalArgument).
- A refresh that returns the identical set → “No changes”, cache timestamp still advanced, screen
  unchanged, no flicker.
- A refresh mid-flight when the user leaves the section → job cancelled, no stale write, no toast on
  a dead screen.
- Account change during a forced refresh → generation guard stops the old account’s data being
  written back (ProviderCatalog/LiveCatalog).
- Reduce-motion on → loader static, refresh spinner reduced, search snap-collapse keeps focus on the
  magnifier.
- Live hero with no artwork → gradient floor, never flat black; with artwork → unchanged.
