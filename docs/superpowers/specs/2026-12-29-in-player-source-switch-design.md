# In-player source switch — design

**Intent:** While a movie or episode is playing, give the viewer a **Sources** button in the
player controls that opens a list of every playable source for that title and switches to the one
they pick, keeping their exact position. Models StreamEverything's in-player source chooser.

**Why:** The default Play picks one source by quality only; it can be a bad/CAM/wrong-language
copy. Today the only way to change source is to back out to the Title page. The viewer should swap
source without losing their place.

## Scope (user chose "full parity")
- Applies to VOD: **movies and series episodes**. NOT live TV (single stream, no sources).
- The button appears whenever the player has **≥2 sources** for the current title.
- Sources are available both when launched from the **Title page** and when **resumed from the
  Continue Watching row** (looked up by `(kind, tmdbId)`; for episodes, by season/episode).
- Switching **keeps the current playback position** and preserves the subtitle selection.

## Non-goals
- No change to how the *default* source is chosen, to live playback, or to the Title page.
- The chosen source is **not persisted** — a later play starts from the default again (matches today).
- No new network permissions, no telemetry. Secret-safety unchanged (never log/persist a stream URL).

## Design

### Source model
`player/PlayerSource.kt`: `data class PlayerSource(val label: String, val url: String)`.
Label = `listOfNotNull(quality, language).joinToString(" ").ifEmpty { rawName }` for a movie
`ProviderEntry`; the episode equivalent for a `ProviderEpisode`. (Mirrors the existing
`OtherSources` label on the Title page.) The player is handed a precomputed `List<PlayerSource>`
plus the `url` it starts on, so it never needs the catalog/XtreamClient itself.

### Threading
`Screen.Player` and `Navigator.playFromLink` gain `sources: List<PlayerSource> = emptyList()`.
- **Title page / slideshow MOVIE play:** passes
  `title.sources.map { PlayerSource(label(it), movieUrl(it)) }` directly (sources already in hand).
- **Episodes (Title page) and ALL Continue-Watching resumes:** resolved by ONE suspend
  `sourcesFor(...)` lookup, computed lazily at play time so the Chromecast only fetches when the
  player actually opens (not eagerly on every series-page visit):
  - movie resume: `catalogIndex.matcher().match(summaryFor(item))` (by `(MOVIE, tmdbId)`) → `movieUrl`;
  - episode (title-page or resume): fetch the series' `season/episode` providers across its copies
    for `(SERIES, tmdbId, season, episode)` → `episodeUrl`.
  If the lookup yields nothing (title not in the current catalog), sources stay empty and the
  button simply does not appear — graceful, never an error.

### Player UI + switch
- Add an `addSourcesButton { openSourcePicker() }` to the custom `PlayerControlView`, next to the
  subtitles button, shown only when `sources.size > 1`.
- `SourcePicker` (mirrors the existing `SubtitlePicker`): lists each source's label, marks the one
  currently playing with `✓` (matched by url), `onPick(PlayerSource)`, takes focus like the
  subtitle picker, Back closes it.
- **Switch** = the exact reopen-at-position mechanic the subtitle code already uses:
  `val position = player.currentPosition; player.setMediaItem(MediaItem(uri = picked.url)[, with the
  current subtitle config if subtitles are on], position); player.prepare()`. Track `currentUrl`
  in player state so the picker marks the right source and a no-op pick (same url) does nothing.
  Subtitles that were on are re-applied to the new stream; off stays off.

## Tasks
1. `PlayerSource` + movie label helper + thread `sources` through `Screen.Player`/`Navigator`; wire
   the **Title-page MOVIE** play to pass sources. (no episodes, no resume, no player UI) — **DONE** (`2d44afd`)
2. Player **Sources button + `SourcePicker` + seamless in-place switch** (position + subtitles kept),
   plus wire the **slideshow/hero MOVIE** play to pass its sources too (button appears wherever ≥2).
3. **On-demand `sourcesFor(...)`** used for BOTH title-page episodes AND every Continue-Watching
   resume: movies by matcher (tmdbId), episodes by the series' season/episode providers; resolved
   lazily at play time. Wire title-page episode play and both resume plays through it.
4. Device verification on the TV.

## Review focus (inputs the tests must pin)
- A title with one source → **no** button (size ≤ 1).
- Picking the source already playing → **no reload** (same url), position untouched.
- Switch while subtitles are ON → subtitles stay on the new stream.
- Resume of a title absent from the catalog → empty sources, button hidden, no crash.
- Secret-safety: a `PlayerSource.url` is a stream URL — it is never logged or persisted (it lives
  only in memory in `Screen.Player`, like today's single `url`).
