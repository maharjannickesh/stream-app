# Trending Screensaver — Design

## Intent / why
When xStream sits idle on a browsing screen, show a cinematic slideshow of the trending movies &
shows we already have, like Apple TV / Google TV screensavers. Ambient, attractive, and a soft nudge
back into the catalog. User asked for it directly ("a collection of all the movies and shows we have
in the trending; if the app goes idle ~3 minutes the screensaver starts").

## Goals
- After **3 minutes** of no remote input on a non-player screen, fade in a full-screen slideshow of
  trending titles: one backdrop at a time, slow cross-fade + gentle Ken-Burns zoom, small
  title + year caption.
- **Any remote key dismisses** it instantly and returns the user exactly where they were.
- **OK (DPAD_CENTER)** on the shown title opens that title's page (then dismiss); **Back** just
  dismisses.
- Reuses the cached trending set (`HomeContent.slides`) — no new network.

## Non-goals / anti-goals
- **Never** starts during video playback (the user is watching; the player already keeps the screen
  awake). If the top screen is `Screen.Player`, the screensaver stays disarmed.
- Not a poster collage/mosaic (user chose the cinematic slideshow; the weak Chromecast GPU favors it).
- Does not fetch, cache, or persist anything. Does not touch resume/favorites/recents or any secret.
  Never logs a stream URL.
- No Settings toggle in v1 (always on, 3-minute fixed timeout). Can be added later.

## Constraints (Global)
- Android TV, Compose for TV, Media3, Kotlin, JDK 21. Chromecast GTV 4K (2 GB) is the target — keep
  the animation cheap (one image cross-fading, subtle scale only).
- Respect reduce-motion: when `reduceMotion()` is true, cross-fade with `snap()` (no zoom), exactly
  as `home/Slideshow.kt` already does.
- While active, keep the screen on so the system screensaver doesn't fight it.
- If the trending set is empty, never arm.

## Approach (chosen)
A root-level overlay in `MainActivity`, driven by an idle timer:
1. **Idle tracking** — override `Activity.onUserInteraction()` (Android calls it on every key/touch
   dispatched to the activity) to record `lastInteractionMs = SystemClock.elapsedRealtime()`. A
   pure helper decides arming.
2. **Timer** — a coroutine that, while not playing and not already active, checks every ~15 s
   whether `now - lastInteractionMs >= IDLE_MS` and trending is non-empty, and if so activates.
3. **Overlay** — a full-screen `Screensaver` composable layered above `Screens()` when active,
   cross-fading trending backdrops (reusing the Coil + Crossfade pattern from `Slideshow.kt`), with
   a title/year caption and a subtle zoom. It owns a `BackHandler` + `onKeyEvent` + focusable
   surface so the first key is consumed by the dismiss (not acted on underneath): any key →
   deactivate + reset `lastInteractionMs`; OK → open the current `PlayableTitle` then deactivate.
4. **Playback suppression** — the timer reads the nav top; if it is `Screen.Player`, it does not arm
   (and if somehow active when playback starts, it deactivates).

Alternatives rejected: poster-collage wall (GPU risk, user chose slideshow); a system DreamService
(can't reuse the app's in-memory trending list and navigation; heavier).

## Decisions left to the builder
- Exact slide interval (~8 s) and cross-fade duration (reuse `CROSSFADE_MS`), zoom scale (~1.0→1.06).
- Slide order (shuffle once, then cycle).
- Whether the idle check is a `while(isActive){ delay() }` loop or a derived timer — either is fine.
