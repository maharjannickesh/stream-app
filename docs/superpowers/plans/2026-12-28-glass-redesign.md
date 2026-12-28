# Glass Redesign (Phase 1 — visual) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development. Steps use checkbox (`- [ ]`) syntax.

**Goal:** Restyle the TV app from the amber/portrait look to a neutral frosted-glass look: frosted-white accent (no yellow), faux-glass floating surfaces (no live blur), rounded/pill buttons, a pinned glass top menu, a taller 3/4 hero, and a landscape Most Popular rail. Home layout only in this phase; Continue Watching and player subtitles are later phases.

**Architecture:** A token/primitive layer (new palette + a `Modifier.glass` that draws a translucent fill + hairline border + soft shadow, no `RenderEffect` blur — chosen for the weak Chromecast GPU) that the home composables consume. No reducer/data changes; this is presentation only. Verified by screenshots, not unit tests.

**Tech Stack:** Kotlin, Jetpack Compose for TV.

**Spec:** the in-conversation apple-design direction (2026-12-28) + the user's decisions: accent = frosted white/silver; glass = faux (no live blur); hero 2/3 → 3/4; rails portrait → landscape; pinned glass menu; rounded buttons.

**Design authority (apple-design Liquid Glass, faux translation):** glass belongs only on the floating layer (menu, preview panel, buttons) — never on backdrops/content; keep labels monochrome; reserve the accent for the one prominent action (Play) and the selected/focused state; use a hairline light border + the existing dark scrim for legibility over the hero media.

## Global Constraints
- Package `com.nickesh.streamapp`. No telemetry/analytics/location. No secrets logged/persisted.
- **No live backdrop blur** (`RenderEffect`/`blur()`), anywhere — it must stay smooth at 60fps on the Chromecast. Faux-glass = translucent fill + 1dp hairline border + soft shadow + existing gradients.
- **No amber/yellow anywhere.** The accent is frosted white/silver. Grep must find no remaining `0xFFFFB020`.
- Focus must remain unmistakable on a D-pad TV (the white focus ring + scale).
- Keep all existing focus/dwell/navigation behavior and the reduce-motion gating intact — this is a restyle, not a behavior change.

## New design tokens (exact values)
- `Background = Color(0xFF0A0C11)` (cooler, slightly deeper than the old 0B0D12)
- `Surface = Color(0xFF12151C)` (opaque fallback for content cards)
- `Text = Color(0xFFF2F4F8)`, `TextSecondary = Color(0xFF9AA3B2)` (unchanged)
- `Accent = Color(0xFFE8ECF2)` (frosted white/silver — replaces amber `0xFFFFB020`)
- `AccentInk = Color(0xFF0A0C11)` (dark text/icon on a frosted-white fill)
- `Focus = Color(0xFFFFFFFF)` (white focus ring)
- Glass: `GlassFill = Color(0xFF141A24).copy(alpha = 0.55f)`, `GlassFillStrong = Color(0xFF141A24).copy(alpha = 0.72f)`, `GlassBorder = Color.White.copy(alpha = 0.14f)`, `GlassHighlight = Color.White.copy(alpha = 0.06f)`
- Radii: `ButtonRadius = 28.dp` (pill for ~56dp-tall buttons), `MenuItemRadius = 16.dp`, `CardRadius = 14.dp`, `PanelRadius = 24.dp`
- Layout: `HeroFraction = 0.75f` → hero height `810.dp` (was ~720); landscape card `CardW = 300.dp`, `CardH = 169.dp` (16:9), replacing `PosterW/H` (220×330)

## Review Focus
- A title with **no backdrop** image → landscape card must fall back gracefully (poster cropped to 16:9, or the existing placeholder), never a blank/stretched card. (Task 2)
- The 3/4 hero + a landscape row + the glass menu must all fit on 1080 with the "Most Popular" label visible and nothing clipped under the bottom safe area. (Task 2 screenshot)
- Glass over the bright part of a hero backdrop must keep menu labels legible (hairline + scrim), not wash out. (Task 2 screenshot)
- No amber remains on any screen, including the title page Play/trailer buttons. (Task 3 + grep)
- The white focus ring must stay visible against a frosted-white Play button (don't let white-on-white hide focus). (Task 2)

---

### Task 1: Design tokens + faux-glass primitive + white focus/accent

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/ui/theme/Tokens.kt` (new palette + glass + radius + layout tokens above)
- Create: `app/src/main/java/com/nickesh/streamapp/ui/Glass.kt` — `fun Modifier.glass(shape: Shape, strong: Boolean = false): Modifier` drawing `GlassFill`/`GlassFillStrong` + a 1dp `GlassBorder` stroke + a subtle shadow (`Modifier.shadow` with low elevation, clipped to shape). NO blur.
- Modify: `app/src/main/java/com/nickesh/streamapp/ui/Focusable.kt` — the focus ring color → `Tokens.Focus` (white).

**Interfaces:**
- Produces: the tokens above; `Modifier.glass(shape, strong)`.

- [ ] **Step 1:** Rewrite `Tokens` with the exact values in "New design tokens". Remove the amber `Accent`. Keep `SafeH/SafeV`, `FocusScale`, `FocusBorder`, `FocusMs`, `PanelMs`. Add `AccentInk`, `Focus`, the glass colors, the radii, `CardW`, `CardH`, `HeroFraction`. Keep `PosterW/PosterH` only if still referenced; otherwise remove once Task 2 drops them (leave for now to keep the build green).
- [ ] **Step 2:** Add `ui/Glass.kt` with `Modifier.glass(...)`. One reusable modifier; faux only.
- [ ] **Step 3:** Point `Focusable.kt`'s focus border at `Tokens.Focus`.
- [ ] **Step 4:** Build (`caffeinate -dimsu env JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest :app:assembleDebug`). All existing tests stay green (no logic change). Grep `0xFFFFB020` → expect only incidental/none.
- [ ] **Step 5:** Commit (`git add` Tokens.kt, Glass.kt, Focusable.kt), message `feat: frosted-glass tokens, glass modifier, white focus ring`.

---

### Task 2: Home redesign — glass sticky menu, 3/4 hero, pill buttons, landscape Most Popular, glass panel

**Files:**
- Modify: `home/TopMenu.kt` — pin the menu as a glass bar: give the menu `Box` `Modifier.glass(RoundedCornerShape(0.dp))`-style treatment (translucent fill + hairline BOTTOM border) kept at the top; selected item uses the frosted-white accent (a brighter fill/text), others monochrome; keep the SparkleIcon AI item neutral; keep both end focus guards and the opened/menuFocus logic.
- Modify: `home/Slideshow.kt` — hero height to 810 (`HeroFraction`); restyle `SlideButton`: pill (`ButtonRadius`), Play = frosted-white fill (`Tokens.Accent`) with `AccentInk` label (prominent primary), More info = `Modifier.glass` with `Text` label; the "TRENDING TODAY" eyebrow becomes neutral (`TextSecondary` or a bright silver, not amber); reposition buttons/dots/text for the taller hero.
- Modify: `home/PopularRow.kt` — landscape cards: size `CardW`×`CardH` (16:9), `CardRadius`; use `summary.backdropUrl` with a fallback to `posterUrl`/placeholder (cropped to fill); DwellRing arc color → `Tokens.Accent`; keep the BringIntoView/scroll logic.
- Modify: `home/PreviewPanel.kt` — `Modifier.glass(..., strong = true)` panel with `PanelRadius`; adjust for the landscape context; monochrome text.
- Modify: `home/HomeScreen.kt` — retune `SlideshowHeight`/`RowTop`/`RowTopOpen`/`PanelTop` so the 810 hero + the landscape row + label fit cleanly on 1080 with the menu pinned on top; the Skeleton's placeholder blocks updated to the landscape card size.

**Interfaces:** Consumes Task 1 tokens + `Modifier.glass`.

- [ ] **Step 1:** Restyle TopMenu as a pinned glass bar (frosted-white selected state, monochrome rest).
- [ ] **Step 2:** Slideshow: 810 hero, pill buttons (frosted-white Play + glass More info), neutral eyebrow, repositioned.
- [ ] **Step 3:** PopularRow: landscape 16:9 cards from backdrop (fallback poster), rounded, white dwell ring.
- [ ] **Step 4:** PreviewPanel: glass panel.
- [ ] **Step 5:** HomeScreen: retune the layout constants + skeleton blocks so nothing clips; keep behavior.
- [ ] **Step 6:** Build + full suite green. Capture emulator screenshots at 1920×1080 (TV may be in use): resting home, and panel-open. Save to the workspace `shots/`. Confirm: no amber, pinned glass menu, 3/4 hero, landscape rail, white focus visible on Play.
- [ ] **Step 7:** Commit (named files), message `feat: glass sticky menu, 3/4 hero, landscape Most Popular, glass preview`.

---

### Task 3: Consistency — title page + remaining surfaces off amber, onto pill/glass

**Files:**
- Modify: `title/TitleScreen.kt` — Play / Play-trailer / season / episode action buttons to pill (`ButtonRadius`) + the frosted-white-primary / glass-secondary treatment; any amber accent → `Tokens.Accent`/glass; backdrop + text untouched (content layer).
- Modify: `title/EpisodeRow.kt` and `ui/PlaceholderScreen.kt` / `ui/Placeholder.kt` only if they reference the old accent or square button chrome.
- Modify: `home/HomeScreen.kt` `Failure`/`Retry` button → pill + glass (if not already consistent).

- [ ] **Step 1:** Restyle the title-page action buttons (pill, frosted-white primary Play, glass others, no amber). Keep the season/episode selection behavior.
- [ ] **Step 2:** Sweep remaining surfaces (Retry, placeholder screens) for amber/square chrome; bring to the new tokens.
- [ ] **Step 3:** Build + suite green; grep the whole `app/src/main` for `0xFFFFB020` → none. Capture an emulator screenshot of a movie title page and a series title page.
- [ ] **Step 4:** Commit (named files), message `feat: title page and remaining surfaces to frosted-glass style`.

---

## Self-review notes
- Presentation only; no reducer/data/test-logic changes, so the 99 existing unit tests must stay green throughout.
- Token names are consumed consistently across tasks (`Accent`, `AccentInk`, `Focus`, `GlassFill*`, `GlassBorder`, `ButtonRadius`, `CardW/H`, `HeroFraction`).
- Phase note (not this plan): Continue Watching (next phase) adds a second landscape row above Most Popular, which will require the home to become a vertically scrollable column under the 3/4 hero — out of scope here.
