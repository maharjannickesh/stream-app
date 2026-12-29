# Background Library Refresh — Design

## Intent & why

A full provider-catalog fetch is inherently slow on the Chromecast: the provider
returns ~240,771 entries / 36.5 MB, which took ~5.5 minutes end to end in a live
measurement (the index build is only ~18 s of that; the rest is the network
fetch). Blocking the screen for it makes the app feel broken.

Two paths block today:
- **"Refresh all content"** does `viewModelStore.clear()` + `clearContentCaches()`
  + `recreate()` — blanks the screen and forces a full synchronous reload.
- **A cached catalog older than 24 h** causes `ProviderCatalog.entries()` to
  return null and re-fetch synchronously on the next launch — the same multi-minute
  block, now on startup.

Goal: the library should **almost never make the user wait**. Serve whatever
catalog we already have, instantly, and refresh in the background. The only
unavoidable wait is a brand-new install with no cache at all.

## Goals

- The manual button runs **fully in the background**; the TV stays usable; new
  content swaps in under the user when ready.
- **Launch never blocks on a stale catalog**: serve the cached catalog even if
  >24 h old, then refresh behind it.
- **Proactively refresh before expiry** (~23 h) while the app is active, so the
  cache rarely even reaches the stale state.
- Watch progress, favorites, recents, and the user's current navigation/place are
  untouched by any refresh.
- In-app indicators only: a "Refreshing…" chip while running, a toast on start and
  on finish.

## Non-goals (v1)

- OS-level scheduled refresh while the app is fully closed (WorkManager/alarms).
  Not needed: "proactive while active" + "serve-stale-and-refresh on launch"
  together already mean the user never waits.
- System (OS) notifications. Using in-app chip + toasts (decided — TV system
  notifications are unreliable).
- Changing *what* a refresh fetches beyond: provider catalog, Live categories, and
  the TMDB-derived Home/section content that is already recomputed from the matcher.

## Anti-goals (a failure even if it "works")

- A refresh that blanks the screen, resets navigation, or loses the user's place.
- A background rebuild that janks playback or freezes the UI.
- Losing or altering watch progress, favorites, or recents.
- Two refreshes at once, or a refresh storm.

## Decisions (confirmed with the user)

- **Button:** renamed **"Update library"**, moved out of the Save / Test-connection
  row into its **own "Library" section** in Settings, with copy such as: *"Fetches
  the latest movies, series and channels from your provider. Your watch history and
  favorites are kept."*
- **Indicators:** in-app only. A small **"Refreshing…" chip** near the top bar while
  a refresh runs; a **toast on start** ("Updating your library…") and a **toast on
  finish** ("Library updated", or "Couldn't update — still using your saved library"
  on failure).

## Approaches considered (the "how")

1. **App-scoped RefreshCoordinator + stale-while-revalidate catalog (chosen).**
   `ProviderCatalog.entries()` returns the cached catalog instantly whatever its
   age, and reports staleness. A single application-scoped `RefreshCoordinator`
   owns every background refresh (manual button, launch-if-stale, proactive
   pre-expiry), rebuilds the one shared `CatalogIndex`, and nudges Home and the
   sections to re-pull. Its state drives the chip and toasts.
   - *Trade-off:* adds a small amount of shared state (the coordinator) and a
     rebuild path on `CatalogIndex`; in return the UI logic stays simple and reuses
     the stale-while-revalidate machinery Home already has (`refreshInBackground` /
     `applyRefresh`).
2. **WorkManager background job.** Rejected: heavier, aimed at when-the-app-isn't-
   running (which we're explicitly not doing in v1), and harder to wire to in-app
   chip/toast state.
3. **Keep `recreate()` but cover it with a non-blocking overlay.** Rejected:
   `recreate()` still tears down the view models and reloads everything, loses the
   user's place, and does nothing for the launch-blocking path.

## The parts the build will have

- **`RefreshCoordinator`** (application-scoped singleton):
  - `StateFlow<RefreshState>` where `RefreshState` = `Idle | Refreshing | Done(at) |
    Failed`.
  - `refresh()` — single-flight (a call while already `Refreshing` is ignored);
    used by the manual button, the launch-if-stale check, and the proactive check.
  - Runs: `ProviderCatalog.refresh()` (+ `LiveCatalog.refresh()`), then
    `CatalogIndex.rebuild()`, then signals Home/sections to recompute.
  - Respects the existing `ProviderCatalog` generation guard so a refresh that was
    in flight across an account change never writes the new account's cache.
- **`ProviderCatalog`** stale-while-revalidate:
  - `entries()` returns the cached catalog whenever a cache exists, regardless of
    age (never blocks on the network when there is anything to show); only a missing
    cache fetches synchronously.
  - Exposes the cache's age / staleness so the coordinator can decide to refresh
    behind it, and a `refresh()` that force-fetches and writes.
- **`CatalogIndex`** gains a `rebuild()` (or invalidate-then-rebuild) so the
  coordinator can swap in a matcher built from the new catalog **atomically** —
  readers always see a complete matcher, never a half-built one.
- **Triggers:**
  - (a) manual "Update library" button → `coordinator.refresh()`.
  - (b) on app start / resume: if the catalog is stale (or missing-but-cached),
    `coordinator.refresh()` behind the served content.
  - (c) a lightweight age check while the app is active that fires
    `coordinator.refresh()` as the cache nears expiry (~23 h).
  - First-ever launch with **no** cache still shows the loader (nothing to serve).
- **Settings:** new "Library" section renders the "Update library" button and binds
  it to the coordinator; the button row in `CredentialForm` loses "Refresh all
  content". The top-bar chip observes `RefreshState`.

## Left to the builder

- Exact chip placement/styling within the existing `Tokens` / top-bar layout.
- Final toast strings (from the copy above).
- The proactive age-check cadence (e.g., check on resume + every N minutes while
  active; threshold ~23 h).

## Review focus (inputs the spec implies — pin each with a test)

- **First-ever launch, no cache:** still loads; coordinator handles an empty/missing
  catalog without crashing.
- **Refresh failure (provider down):** keep serving the stale library; state →
  `Failed`; finish toast says so; a later trigger retries.
- **Double-tap / tap during a running refresh:** single-flight; exactly one job.
- **Account change during/after a refresh:** the in-flight refresh must not write
  the new account's cache (existing generation guard) and must not swap a wrong-
  account matcher in.
- **Matcher swap mid-browse:** a reader calling `matcher()` during a rebuild always
  gets a complete matcher (old or new), never a partial one.
- **User data:** watch progress, favorites, recents are untouched by every refresh
  path.
