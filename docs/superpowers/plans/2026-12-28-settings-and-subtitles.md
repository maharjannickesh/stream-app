# Settings, On-Device Credentials & Subtitles Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development. Task 1 is the foundation (first, alone). Then TWO streams run in PARALLEL: the Settings stream (Task 2 → Task 3) and the Subtitles stream (Task 4). They share no files if Task 1's `AppConfig`/config singleton is used as the seam.

**Goal:** Move all credentials out of the compiled app into encrypted on-device storage the user enters at runtime (a guided first-run Setup screen + a Settings screen, editable by remote OR by scanning a QR to fill the form from a phone), and add Wyzie subtitles to the player.

**Architecture:** An app-level encrypted `ConfigStore` (EncryptedSharedPreferences) holds `AppConfig` (Xtream host/user/pass, TMDB key, Wyzie key, subtitle language), seeded once from the current `BuildConfig` values on first run, then the single source of truth. `MainActivity` builds the Xtream/TMDB clients from it (and rebuilds when it changes) and shows a Setup gate until it's configured. A transient on-device HTTP server (NanoHTTPD) serves the same form to a phone on the LAN, reached by a QR (ZXing), token-gated. The player fetches Wyzie subtitles by the playing title's TMDB id + season/episode using the stored Wyzie key, and sideloads the chosen track into Media3.

**Tech Stack:** Kotlin 2.2.10, Compose for TV, Media3, OkHttp, kotlinx.serialization, JDK 21. New deps: `androidx.security:security-crypto` (EncryptedSharedPreferences), `org.nanohttpd:nanohttpd`, `com.google.zxing:core` (QR). Build: `caffeinate -dimsu env JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest :app:assembleDebug`.

**Spec:** this conversation + the approved Settings/Setup + phone-QR mockup (scratchpad/mockup-settings.html). Base branch: `home-screen`.

## Global Constraints

- **Secrets never in logs, `toString`, or the embedded server beyond the LAN.** Credentials live only in encrypted on-device storage; the compiled app ships no real keys (BuildConfig is only a one-time migration seed from the user's gitignored secrets). Do not print the Xtream password, any key, or a stream URL.
- **Encrypted at rest:** use EncryptedSharedPreferences (AES-256) for the config. Tolerate first-run (no file) and a decrypt failure (treat as unconfigured, don't crash).
- **Phone companion is LAN-only and transient:** the server runs ONLY while the Setup/Settings screen is visible, and accepts a save only with the one-time token embedded in the QR URL. No cloud, no port forwarding. The served phone form starts blank for secret fields (don't broadcast existing secrets). Plain HTTP on the LAN is acceptable for this personal app; note it.
- **Port must not collide with the TV Launcher.** The user runs the sibling TV Launcher app, whose own phone-companion binds an OS-assigned ephemeral port (`port = 0`, then reads the bound port). Do the SAME here: start NanoHTTPD on **port 0** and read the actual listening port (`getListeningPort()`) for the QR URL. Because the OS never hands out an in-use port, the two apps' servers can never collide even when both are open. NEVER hard-code a fixed port (the "8080" in the mockup is illustrative only).
- **Font:** all new UI uses `Outfit` (the app default is already Outfit via LocalTextStyle). No live blur, no amber `0xFFFFB020`; frosted-glass tokens from `ui/theme/Tokens.kt`.
- **No telemetry/analytics/location.** Preserve existing behavior (home/dwell/Continue Watching). Stage only named files; never `git add -A`.

## Review Focus

- First launch with an empty store shows the **Setup** screen (seeded from BuildConfig if those values exist), not a crash or an empty home.
- A decrypt failure or corrupt config file → treated as unconfigured, Setup shown, no crash.
- Saving new Xtream creds **rebuilds the clients** so the home reloads against the new provider (no stale client bound to old creds).
- The embedded server rejects a POST without the valid token; it is stopped when leaving Settings/Setup (no socket leak, no lingering server).
- With no Wyzie key set, the player's subtitle control offers nothing (and never calls Wyzie); with a key, a failed/empty Wyzie response degrades gracefully (no crash, a 'no subtitles' state).
- The Wyzie subtitle `url` is fetched and sideloaded; a wrong/expired track doesn't crash playback.

## Shared interface (pin so the parallel streams agree)

```kotlin
// config/AppConfig.kt
@Serializable data class AppConfig(
    val xtreamHost: String = "", val xtreamUser: String = "", val xtreamPass: String = "",
    val tmdbKey: String = "", val wyzieKey: String = "", val subtitleLang: String = "en",
) { val isConfigured: Boolean get() = xtreamHost.isNotBlank() && xtreamUser.isNotBlank() && xtreamPass.isNotBlank() && tmdbKey.isNotBlank() }

// config/ConfigStore.kt — app-level singleton seam (init once in MainActivity.onCreate)
object Config {
    fun init(context: Context)              // builds EncryptedSharedPreferences; seeds from BuildConfig once if empty
    val flow: StateFlow<AppConfig>          // reactive: UI + client rebuild observe this
    fun current(): AppConfig
    fun update(config: AppConfig)           // persists encrypted + emits on flow
}
```

---

### Task 1: ConfigStore — encrypted on-device credentials (FOUNDATION, do first alone)

**Files:** Create `config/AppConfig.kt`, `config/ConfigStore.kt`; Test `config/AppConfigTest.kt` (+ a logic test for the store's merge/seed using a fake backing map abstraction). Add `androidx.security:security-crypto` to the version catalog + app build.gradle.

**Interfaces:** Produces `AppConfig` + the `Config` singleton above.

- [ ] Add the dependency; `AppConfig` with `isConfigured`. Unit-test `isConfigured` (all-present true; any blank false) and serialization round-trip.
- [ ] `ConfigStore` behind an interface so the seed/merge logic is unit-testable with a fake `Map`-backed store: on `init`, if the store has no saved config, seed from `BuildConfig.XTREAM_*`/`TMDB_KEY` (migration) and persist; expose `flow`/`current`/`update`. The Android impl uses EncryptedSharedPreferences (MasterKey AES256-GCM); a decrypt/read failure yields an empty `AppConfig` (unconfigured), no throw.
- [ ] Unit-test the seed logic (empty store seeds from provided defaults once; a non-empty store is not overwritten) against the fake backing store. Build + tests green. Commit (stage AppConfig.kt, ConfigStore.kt, tests, gradle/catalog).

### Task 2 (Settings stream, after Task 1): clients from config + Setup gate + Settings & Setup screens

**Files:** Modify `MainActivity.kt` (init `Config`; build XtreamClient/TmdbClient from `Config.current()`, rebuild on `flow` change; show Setup when `!isConfigured`; open Settings from the gear), `nav/Navigator.kt` (add `Screen.Setup`, `Screen.Settings`; `sectionOf`); Create `ui/settings/SettingsScreen.kt`, `ui/settings/SetupScreen.kt`, and a shared `ui/settings/CredentialForm.kt` (focusable glass rows, Outfit, masked secrets with OK-to-reveal, a value editor that opens the TV keyboard, Save + "Test connection" that does a cheap Xtream auth check). The gear in `home/TopMenu.kt` routes to Settings.

**Interfaces:** Consumes `Config`. Produces the Settings/Setup screens and a `Screen.Settings`/`Screen.Setup` the companion server (Task 3) will mount its lifecycle against. Does NOT edit `PlayerScreen` or add Wyzie.

- [ ] Build clients from `Config` and rebuild on change; Setup gate; Navigator screens; the gear opens Settings. Setup only appears when unconfigured and routes to home once saved (clients rebuilt).
- [ ] The Setup + Settings UI per the mockup (Account/Metadata/Subtitles sections; Wyzie key + default language fields; masked secrets; Save; Test connection). Editing a field opens the system IME (TV keyboard). Build + emulator screenshots (Setup, Settings). Commit.

### Task 3 (Settings stream, after Task 2): phone companion — web server + QR

**Files:** Create `companion/CompanionServer.kt` (NanoHTTPD: `GET /` serves an HTML form matching the fields, `POST /save?t=<token>` writes to `Config`; blank secret fields; token required), `companion/Qr.kt` (ZXing → an ImageBitmap). Modify `SettingsScreen`/`SetupScreen` to start the server while visible (bind **port 0** — OS-assigned ephemeral, then read `getListeningPort()`; token-gated), show the QR card (QR of `http://<wifi-ip>:<boundPort>/?t=<token>`, the address, a live "waiting / received ✓" state driven by `Config.flow`), and stop the server on leave. Add `nanohttpd` + `zxing:core` deps. Mirror the TV Launcher's `ConnectServer` pattern (port 0, one-time code in the path/query, 404 on wrong/missing code, never log the body or query) so the two apps' companion servers never collide.

**Interfaces:** Consumes `Config` + the Settings/Setup screens from Task 2.

- [ ] The server (GET form, POST save with token gate, writes `Config`); the device Wi-Fi IP + a random port + one-time token; lifecycle tied to the screen (DisposableEffect start/stop). QR bitmap in the card; the TV fields + "received ✓" update live when the phone submits. Build + screenshot (QR visible). Commit.

### Task 4 (Subtitles stream, PARALLEL with Tasks 2-3, after Task 1): Wyzie subtitles in the player

**Files:** Create `data/WyzieClient.kt` (OkHttp: `GET https://sub.wyzie.io/search?id=<tmdbId>&key=<wyzieKey>[&season=&episode=][&language=]&format=srt,vtt&to=vtt`, parse the JSON list into `Subtitle(url, display, language, format)`); Test `data/WyzieClientTest.kt` (parse a sample response). Modify `player/PlayerScreen.kt` to add a **CC/subtitles control**: when `Config.current().wyzieKey` is non-blank AND the player was opened with a `ResumeItem` (carries tmdbId/kind/season/episode), fetch subtitles, show a language picker, and sideload the chosen track via Media3 `MediaItem.SubtitleConfiguration` (or a merging source) + enable the text track; an "Off" option. Reads the Wyzie key from the `Config` singleton — does NOT edit MainActivity.

**Interfaces:** Consumes `Config` + the `ResumeItem` identity already on `Screen.Player`. Independent of Tasks 2-3 (touches only WyzieClient + PlayerScreen).

- [ ] WyzieClient with a parse test (map the documented fields: `url`, `display`, `language`, `format`). Handle an empty/failed response as an empty list.
- [ ] Player CC control: no key → control absent/empty, Wyzie never called; with a key → fetch by tmdbId(+season/episode), pick a language, sideload + enable; "Off" clears it; a bad track doesn't crash. Build + (if feasible) an emulator screenshot of the subtitle picker. Commit.
