# Home screen: design brief for Claude Design

Working project name: `stream-app` (placeholder, not decided).
Date: 2026-12-28. Status: approved by owner 2026-12-28 ("good for now, change later if needed").

## What this is

A new Android TV app (Chromecast with Google TV, 1920x1080, used from a sofa with a D-pad remote) that streams movies, series and live TV from an IPTV provider. It replaces an existing app whose features we keep but whose interface we are redesigning. This brief covers the **home screen only**, the preview panel that expands from it, and the full-screen title page.

Please produce an interactive HTML/CSS prototype at 1920x1080 that can be driven with the keyboard arrow keys, Enter (OK) and Escape (Back), so remote behaviour can be felt.

Items marked **(decided)** came from the owner. Items marked **(proposed)** are the brief writer's calls and are open to change.

## Goals

- A home screen that feels like a premium streaming service, led by artwork.
- Everything reachable with a D-pad; focus is always obvious from three metres away.
- A title can be previewed in place without leaving home, and opened full screen with one press.

## Not in this brief

- The Services screen (streaming-service hubs) and the Live TV screen. They appear in the menu only.
- Search results, the AI chat screen, Settings, and the video player.

## Layout, state 1: Home

```
┌──────────────────────────────────────────────────────────┐
│          Home   Services   Live TV   🔍 Search     ✦ AI ⚙│
│                                                          │
│   TRENDING TODAY                                         │
│   Show Title                                             │
│   2024 · Drama · ★ 8.1                                   │
│   Short description…                                     │
│   [▶ Play]  [More info]              ● ○ ○ ○ ○ ○         │
├──────────────────────────────────────────────────────────┤
│ Most Popular                                             │
│ [▢] [▢] [▣] [▢] [▢] [▢] [▢]                              │
└──────────────────────────────────────────────────────────┘
```

### Top menu
- **(decided)** Items: Home, Services, Live TV, then Search. These four sit together in the **centre** of the screen.
- **(decided)** Settings sits in the top right corner.
- **(decided)** AI search is separate from the menu group.
- **(proposed)** AI is its own button on the right, just left of Settings, styled differently from the menu items (accent colour, sparkle icon) so it reads as a different kind of thing.
- **(proposed)** The menu has no solid bar. It floats over the slideshow artwork on a soft top-to-transparent dark gradient. The current section (Home) is marked with a pill or underline.

### Slideshow (top two thirds)
- **(decided)** Takes the top 2/3 of the screen (about 720px of 1080px).
- **(decided)** Shows top recommended or trending-today titles, up to 6 slides.
- **(proposed)** Each slide: full-bleed backdrop image, a left-side dark gradient for legibility, a small "TRENDING TODAY" label, the title (logo artwork when available, text otherwise), one line of facts (year, genre, rating), a two-line description, and two buttons: Play and More info.
- **(proposed)** Slide indicator: six dots, bottom right of the slideshow area.
- **(proposed)** Auto-advance every 8 seconds with a slow crossfade. Left and right change slide by hand when focus is on the slideshow.

### Most Popular row (bottom third)
- **(decided)** A row labelled "Most Popular" with thumbnails.
- **(proposed)** Portrait posters, about 7 visible, the row scrolls horizontally. The focused poster scales up slightly and gets a bright border.

## Layout, state 2: preview panel open (after 3 seconds on a thumbnail)

```
┌──────────────────────────────────────────────────────────┐
│ Most Popular                                             │
│ [▢] [▢] [▣] [▢] [▢] [▢] [▢]                              │
├──────────────────────────────────────────────────────────┤
│ Show Title                                               │
│ 2024 · Drama · ★ 8.1 · 4K · EN · 3 seasons               │
│                                                          │
│ Description, up to five lines…                           │
│                                                          │
│ Cast   (◯)(◯)(◯)(◯)(◯)                                   │
│                                   Press OK for more      │
└──────────────────────────────────────────────────────────┘
```

- **(decided)** The description is an expandable panel below the thumbnails, not a pop-up.
- **(decided)** It opens by itself once a thumbnail has been the active one for **3 seconds**.
- **(decided)** When it opens, the slideshow slides up and away, the Most Popular row moves to the top, and the panel fills the space below.
- **(proposed)** The panel is a read-only preview: title, facts line (year, genre, rating, quality, language, season count for series), description and cast. It has no buttons, so focus stays on the thumbnail row. Actions live on the full-screen title page.
- **(proposed)** The panel uses the title's backdrop, heavily dimmed, as its background.
- **(proposed)** Show a thin progress ring on the focused poster during the 3 seconds, so the wait reads as intentional.

## Layout, state 3: full-screen title page (after pressing OK on a thumbnail)

Movie:
```
┌──────────────────────────────────────────────────────────┐
│ (full-screen backdrop artwork, dark gradient from left)  │
│                                                          │
│ Movie Title                                              │
│ 2024 · 2h 08m · Action · ★ 7.6 · 4K · EN                 │
│ Description…                                             │
│                                                          │
│ [▶ Play]  [Play from start]  [▷ Trailer]                 │
│                                                          │
│ Cast            (◯)(◯)(◯)(◯)(◯)(◯)                       │
│ Other sources   [1080p EN] [4K Hindi] [720p Dual]        │
└──────────────────────────────────────────────────────────┘
```

Series (same page, plus seasons and episodes):
```
┌──────────────────────────────────────────────────────────┐
│ (full-screen backdrop artwork, dark gradient from left)  │
│ Series Title                                             │
│ 2022– · 3 seasons · Drama · ★ 8.4 · 4K · EN              │
│ Description…                                             │
│ [▶ Play S2 E4]  [▷ Trailer]                              │
│                                                          │
│ [Season 1] [Season 2] [Season 3]                         │
│ [E1 ▭] [E2 ▭] [E3 ▭] [E4 ▭] [E5 ▭] →                     │
│  E4 · Episode name · 52m — one-line episode summary      │
│ Cast            (◯)(◯)(◯)(◯)(◯)(◯)                       │
└──────────────────────────────────────────────────────────┘
```

- **(decided)** Pressing OK on a thumbnail opens a full-screen page with the title's backdrop as the background, the description and other details, and Play and Play trailer.
- **(decided)** For a series the page is the same but also lets the viewer pick a season and an episode.
- **(proposed)** Other details are what the current app's title page carries: year, runtime, genre, rating, quality and language tags, cast with round photos, and Other sources (alternative copies by quality and language).
- **(proposed)** "Play from start" appears only when there is a saved position; then Play reads "Resume".
- **(proposed)** Series: seasons are a row of tabs; episodes are a horizontal row of landscape stills with number, name and length; the focused episode's summary shows beneath. The main Play button targets the next unwatched episode. Watched episodes carry a progress bar.
- **(proposed)** The page scrolls vertically if cast and sources do not fit; the backdrop stays fixed and dims as content scrolls over it.
- **(proposed)** The slideshow's "More info" button opens this same page.

## Remote behaviour

| Where focus is | Key | What happens |
|---|---|---|
| App opens | | Focus starts on the slideshow's Play button **(proposed)** |
| Slideshow | Up | Menu |
| Slideshow | Down | Most Popular row |
| Slideshow | Left / Right | Previous / next slide (Play and More info are reached first) **(proposed)** |
| Slideshow | OK on Play | Starts playback **(proposed)** |
| Slideshow | OK on More info | Opens the full-screen title page **(proposed)** |
| Thumbnail | stays focused 3s | Preview panel opens for it **(decided)** |
| Thumbnail | moves before 3s | Timer restarts on the new thumbnail **(proposed)** |
| Thumbnail | OK | Opens the full-screen title page, whether or not the preview is open **(decided)** |
| Thumbnail, panel open | Left / Right | Panel switches to the new title immediately **(proposed)** |
| Thumbnail, panel open | Up or Back | Panel closes, slideshow returns **(proposed)** |
| Title page | opens | Focus starts on Play **(proposed)** |
| Title page | Down | Seasons, then episodes (series), then cast, then other sources **(proposed)** |
| Title page | OK on an episode | Plays that episode **(proposed)** |
| Title page | Back | Returns to home exactly as it was, focus on the same thumbnail **(proposed)** |
| Menu | OK on Search | Search opens with a keyboard and a mic button; voice input is required **(decided)** |
| Menu | OK on AI | Opens the AI chat assistant **(decided: exists; screen out of scope)** |

Auto-advance pauses while the preview panel is open **(proposed)**.

## Look and feel (all proposed)

- Dark, cinematic. Background `#0B0D12`; surfaces `#151922`; text `#F2F4F8`; secondary text `#9AA3B2`.
- One accent colour for focus and primary buttons: warm amber `#FFB020`. AI button uses a violet `#8B7CFF` to stand apart.
- Type: Inter or similar. Slide title 64px bold; row label 28px; body 24px; nothing below 20px (TV viewing distance).
- Safe area: keep all content 96px from left/right edges and 54px from top/bottom.
- Focus: 1.08x scale, 4px accent border, soft glow. 150ms ease-out. Unfocused items never dim below readable.
- Motion: slideshow-to-panel transition about 350ms, slide up with fade.
- Poster size 220x330 with 12px corners; cast photos 96px circles.

## Content rules (for realistic placeholder data)

- Slideshow and Most Popular are fed by TMDB (trending today, popular), limited to titles the provider carries, so every item is playable **(proposed)**.
- Use a mix of movies and series; at least one series with several seasons so the season and episode pickers are shown.

## Deliverable

One HTML file (plus assets) showing home, the preview panel, and the title page for one movie and one series, with working keyboard navigation and the 3-second dwell.
