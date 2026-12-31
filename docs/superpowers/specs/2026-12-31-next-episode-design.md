# Play-Next-Episode + Next-Episode-in-Continue-Watching — Design

**Date:** 2026-12-31
**App:** xStream (`com.nickesh.streamapp`), Android TV, off branch `home-screen` @ `ab1bcf4`.

## Intent / why

When watching a series, the user wants to flow from one episode to the next without
going back to the series page:

1. A **"Play next episode" button** appears near the end of a series episode (last ~15s).
2. When an episode **finishes**, the **next episode** appears in **Continue Watching**
   (both the in-app rail and the TV's own Continue-watching row), ready to start —
   instead of the series card simply disappearing.

## Decisions (confirmed with the user)

- **Season rollover:** "next episode" rolls across season boundaries — after the last
  episode of a season, the next is the first episode of the next season (by ascending
  season number). Only the very last episode of the series has no next.
- **Button, not autoplay:** the button plays the next episode only when pressed. No
  countdown, no auto-advance.
- **Scope:** series episodes only. Movies and live channels are unaffected (no "next").
- **One card per series, unchanged:** Continue Watching already keeps one card per series
  under key `series-<tmdbId>`. Finishing an episode currently *removes* that card; now it
  becomes the **next** episode (rolled forward) when one exists.

## Goals

- "Play next episode" works both when the episode was opened from the series page **and**
  when it was resumed from Continue Watching (next episode resolved from the provider on
  the fly, like the existing in-player "Sources" lookup).
- The queued next episode shows in Continue Watching at 0 progress (no progress bar, keeps
  the "S1 · E4" sub-label), and plays from the start when selected.
- Once the user actually plays a queued episode, it becomes an ordinary progress entry.

## Non-goals / anti-goals

- No autoplay / countdown.
- No change to movies or live.
- No "previous episode" button.
- **Secret-safety unchanged:** no stream URL, host, password, or provider stream id is
  ever logged or persisted. The queued Continue-Watching entry is an ordinary `ResumeItem`
  (ids + TMDB-image metadata only), exactly like today's entries. Lookups that touch the
  provider (to resolve the next episode's sources) stay in memory, off the main thread,
  and log only the exception class name — identical to the existing `sourcesFor` path.

## Approaches considered

**A. Pass the loaded episode list from the series page into the player.** The series page
already has episodes grouped by season. Rejected as the primary mechanism: the
Continue-Watching resume path has no loaded episode list, so it would need a second code
path anyway.

**B. (chosen) One uniform lazy resolver.** When a VOD episode player opens, it resolves —
once, off the main thread, from the catalog — both the current episode's **sources** and
the **next** episode (its play URL + its own sources). This reuses the exact pattern the
"Sources" button already uses (`sourcesFor`), works identically for the series-page path
and the Continue-Watching-resume path, and fetches the provider's episode list only once
per player (the current code would otherwise fetch it once for sources and again for
next). Movies resolve sources only; next is null.

## How it works

### Data model
- `ResumeItem` gains `queued: Boolean = false` (serialized; default keeps old `resume.json`
  readable). A queued item is a next episode promoted to Continue Watching at position 0.
- `ResumeStore.inProgress()` returns items that are `queued` **or** have progress in
  `[STARTED_MIN, DONE)`. Sort and cap unchanged.
- `progressToSave(...)` clears `queued` (sets it false) on the saved copy — real progress
  means it is no longer merely queued.
- `WatchNextPublisher.belongsInRow(item)` returns true when `item.queued` or progress in
  `[STARTED_MIN, DONE)`, so the queued next episode also appears on the TV's row.

### Next-episode logic (pure)
`nextEpisode(bySeason, season, number): ProviderEpisode?` — the episode after
`(season, number)`: the next higher number in the same season, else the first episode of
the next season (seasons taken in ascending order), else null.

### Playback extras (one resolver)
`PlaybackExtras(sources: List<PlayerSource>, next: NextEpisode?)`, where
`NextEpisode(url, label, resume, sources)` carries everything needed to start the next
episode. `Screen.Player.sourceLoader` becomes `extrasLoader: suspend () -> PlaybackExtras`.
MainActivity's `extrasLoaderFor(resume)` resolves copies + episodes once and builds both
sides.

### Player UI
- Resolve extras in a `LaunchedEffect` (cancelled when the player leaves), as sources are
  today. Hold `next`.
- Show a **"▶ Play next episode"** overlay button when: not live, duration known, next !=
  null, and remaining time ≤ 15s. Focusable; pressing it calls `onPlayNext(next)`.
- `onPlayNext` **replaces** the top player (new `Navigator.replaceTop`) with the next
  episode's player, so Back from the new episode returns to the page you came from, not a
  stack of finished episodes.
- On leaving (and on ON_STOP), after the usual save: if the episode just finished
  (`progress >= DONE`) and `next != null`, write the queued next item to the store and
  publish it to WatchNext (same key, so the finished card becomes the queued-next card).

### In-app Continue Watching rail
A 0-progress (queued) card shows no progress bar but keeps its "S1 · E4" sub-label.

## What's left to the builder

- Exact overlay placement/focus handling of the button within `PlayerScreen`'s `Box`.
- Whether `ContinueRow` hides the progress bar via `progress <= 0f` or an explicit flag
  (either is fine; keep it simple).
