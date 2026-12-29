# Live TV — Design / Spec

**Status:** approved via mockups (scratchpad `mockup-livetv-v4.html` = landing + Countries section + country page; `mockup-livetv-search.html` = search). User approved "this is fine lets build this" 2026-12-28.

**Intent:** Add the fourth section — Live TV — to stream-app: let the user watch the IPTV provider's live channels with the app's own better UI, consistent with Home/Movies/Series, without drowning in the provider's 57,688 channels across 75 regions.

## Goals
- Browse live channels by **content type** (Sports, News, Movies, Entertainment, Kids, Documentary, Music) — the primary surface.
- A separate **Countries** section to browse by country (US · UK · Nepal first, then all 75).
- **Favorites** + **Recently watched** as the fast path.
- **Search** channels by name (same morphing inline search as Movies/Series), instant, over a local index, region-scoped with an "all countries" toggle.
- A **hybrid hero** that reflects the focused channel: when the channel's now-playing EPG program matches TMDB → cinematic backdrop; else the channel logo on a tinted panel; else (no EPG) a plain "Live" logo panel.
- Play a live channel in the existing Media3 player (live mode: no resume/seek).

## Non-goals (v1)
- A full EPG timeline "Guide" grid (the hero shows now/next only; "Guide" button is a placeholder for later).
- Catch-up / timeshift / tv-archive playback.
- Searching by what's airing now (EPG-program search) — later bonus.
- Recording, multi-view, PiP.

## Constraints (binding)
- **Secret-safe everywhere:** never persist/log a stream URL or password. The channel index, favorites, and recents store only ids/name/logo/epg-id/country/category; the play URL is built at tap time (`$host/live/USER/PASS/<stream_id>.ts`), mirroring `ResumeStore`.
- **Weak Chromecast GPU:** faux-glass only, no live blur; reuse existing `Modifier.glass`/`ringedPill`/`PillButton`/`Slideshow`/focus-ring; Outfit font via `LocalTextStyle` (never set a font family on a `Text`); no amber `0xFFFFB020`.
- **Scale:** never hold 57k channels in a hot path. Default region scope (US·UK·Nepal) keeps working sets to a few thousand; the full index is fetched/cached only when the user widens scope ("all countries") or opens a non-default country.
- No telemetry/analytics/location.
- Only the user's own Xtream creds + TMDB key (already in `Config`).

## Approaches considered
1. **Country-first for everything** (every browse keyed by country). Rejected — the user reaches for content types (sports/news), not countries, day to day.
2. **Content-first + one separate Countries section** (chosen). Primary rails are content type, aggregated across the user's regions; a single Countries section is the by-country escape hatch. Matches how the user described it.
3. **Hero:** logo-only vs EPG→TMDB cinematic vs **hybrid** (chosen) — degrade cinematic → logo-panel → plain Live as EPG/TMDB allow, so it never breaks regardless of provider EPG quality.
4. **Search:** per-category only vs **local channel index** (chosen) — an index enables instant global search and also backs the content sections and country pages; region-scoped by default to stay light.

## Confirmed provider data facts (probed 2026-12-28, operator2.barfik.org)
- `get_live_categories` → **928 categories**. Region is the **`XX|` prefix** (`UK| SKY CINEMA ᴴᴰ/ᴿᴬᵂ`): **75 region buckets** (AR 174, US 99, UK 86, ES 56, DE 46, ASIA 32, FR 31, CA 28, …). `ASIA| NEPAL` is promoted to its own **Nepal** section (category 686, **8 channels**).
- **Content buckets** by keyword on the region-stripped name: within US+UK — Sports 51, Entertainment 35, Movies 13, Kids 5, News 3, Documentary 3, Music 1, plus a large General catch-all (BBC iPlayer / 24-7 / Sky Store → shown under **General**/Entertainment).
- `get_live_streams[&category_id=X]` → array; fields used: `stream_id`, `name`, `stream_icon` (logo), `epg_channel_id`, `tv_archive`/`tv_archive_duration`, `category_id`. Filter separator rows whose name is only `#`/decoration.
- **Live play URL:** `$host/live/<user>/<pass>/<stream_id>.ts` (`.ts` = most compatible; Media3 also handles `.m3u8`).
- **EPG:** `get_short_epg&stream_id=X&limit=N` → `{"epg_listings":[…]}`. **`title`/`description` are base64** (`TmV3c2RheQ==`→"Newsday"); each row has `now_playing` (1 = current), `start`/`end` ("YYYY-MM-DD HH:MM:SS"), `start_timestamp`/`stop_timestamp` (unix epoch, drive the progress bar). **UK/US channels have EPG; Nepal channels do not** (`epg_channel_id` empty → logo-first fallback).
- Name cleanup for display: strip the `XX| ` prefix and unicode quality superscripts (ᴴᴰ, ᴿᴬᵂ, ʰᵉᵛᶜ, ⁶⁰ᶠᵖˢ, ☼, ◉…) and codec words (HD/RAW/HEVC/FHD/UHD/4K/8K/VIP). Codec-duplicate categories (`SKY CINEMA ᴴᴰ/ᴿᴬᵂ` vs `ʰᵉᵛᶜ`) may be merged by cleaned name (nicety; can defer).

## The design (what gets built)
1. **Live TV landing** (new `Screen.LiveTv`, section pill already exists): full-bleed hero (hybrid, reflects focused channel) over rails — **★ Favorites**, **◷ Recently watched**, then **content sections** (Sports, News, Movies, Entertainment, Kids, Documentary, Music — only the non-empty ones, scoped to selected regions), then a **🌐 Countries** rail (preview tiles + "See all"). Channel tiles = logo + flag chip + now-playing + live progress (or ● LIVE when no EPG). Focusing a tile updates the hero (Home-style preview).
2. **Countries section** → a grid of all 75 countries (flag + code + count), US·UK·Nepal first.
3. **Country page** → that country's channels: category rails for big countries, one flat grid for small ones (Nepal). Reuses the See-all paged-grid machinery.
4. **Content "See all"** → full grid of that content type across regions.
5. **Search** → the morphing inline bar under the Live TV pill, channel-name search over the cached index, region-scoped with an "all countries" chip; results are channel tiles grouped by country.
6. **Hero enrichment** → for the focused channel only: fetch `get_short_epg` (cached briefly), decode base64, show now/next + progress; if the now-playing title matches TMDB, swap in the backdrop; else logo panel; else plain Live.
7. **Live player** → Media3 plays the built `.ts` URL in a **live mode**: no resume position, no seek/scrub, no resume.json write.
8. **Settings** → a new persisted `AppConfig.liveRegions` (default US·UK·Nepal) picking which regions feed the content sections and default search scope; editable in Settings (+ the phone companion form if cheap).

## Architecture / data flow
- **Channel index** (`LiveIndex`, secret-safe disk cache like `HomeCache`/`ResumeStore`): the live categories (always, tiny) + channels for the selected regions, cached with an age check, refreshed in background after first paint. The index backs sections, country pages, and search. Non-default countries/`all-countries` search fetch+cache on demand.
- **LiveRepository** (mirrors `ServicesRepository`, bound to the hoisted `XtreamClient`/`ProviderCatalog` on the Activity): `categories()`, `channelsByCategory(id)`, `contentSections(regions)`, `countries()`, `countryChannels(region)`, `searchChannels(query, scope)`, `shortEpg(streamId)`.
- **EPG/TMDB enrichment** is lazy and per-focused-channel, independent of catalog size.

## Review focus (inputs the tests must exercise)
- A category/channel name that is only a separator (`##### … #####`) or has no `XX|` prefix → bucketed to "Other", not crashed, separators filtered from channel lists.
- A channel with **empty `epg_channel_id`** (Nepal) → no EPG call, logo-first tile + hero, no "now playing" gap.
- `get_short_epg` with **base64** title AND (defensively) a plain-text title → decode handles both; empty/garbage EPG → logo fallback, no crash.
- An EPG now-playing title that **does not match** TMDB (news/sports) → logo-panel hero, not a blank backdrop.
- **"All countries" search** before the full index is cached → triggers one fetch, shows a loading state, caches, stays instant after; failure → empty + retry, never the whole-app error.
- Region scope with **zero channels** (a region the provider lacks) → empty state, not a crash.
- Account switch / `Config` change → live index + favorites/recents invalidated like other caches (generation-guard / secret-safe, no cross-account bleed).

## Left to the builder
- Exact rail cap per content section (reuse the 10-cap pattern) and paging thresholds.
- Flag emoji mapping from region code (a small lookup; unknown → 🌐).
- Whether to merge codec-duplicate categories in v1 (nicety).
- Debounce/scroll details for live search (reuse `SearchViewModel` idioms; search is local so debounce can be short).
