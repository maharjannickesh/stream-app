# Catalog Index Snapshot — Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the catalog matcher ready in a few seconds on every launch after the first by persisting the built index to disk, instead of re-parsing a 36.5 MB JSON (~36 s) and re-building the index (~20 s) every launch.

**Architecture:** `CatalogIndex.matcher()` currently does `entries()` (parse the cached catalog JSON) + `index()` (build the three lookup maps) on first use, ~56 s measured on the Chromecast, holding a Mutex the whole time so Home, search and watchlist-open all block on it. This plan adds a hand-rolled binary snapshot of the built `CatalogMatcher` written to `cacheDir/provider_catalog.json.index`. On launch, if a valid snapshot exists (same catalog, same app version, same format), it is read back in a few seconds and neither the JSON parse nor the index build runs. The snapshot is stamped with the catalog's `fetchedAt` (already kept as a sidecar by `ProviderCatalog`) plus the app `versionCode` and a format version; any mismatch rebuilds. A small UX guard gives immediate "Preparing your library…" feedback on watchlist-open while the index is still loading.

**Tech Stack:** Kotlin, Android, kotlinx.coroutines (Mutex), hand-rolled `DataInputStream`/`DataOutputStream` binary codec (no new dependency), JUnit.

**Spec:** this plan (diagnosis measured on-device 2026-12-31: `entries()` 36.2 s, index build 19.9 s, total 56.1 s under one lock; watchlist-open after the index is ready = 7 ms).

## Global Constraints

- **Secret-safety (absolute):** never log, persist in a human-readable side effect, or transmit a stream URL, provider host, username, password, or provider streamId. The snapshot persists `ProviderEntry` fields (id, kind, rawName, tmdbId, year, container, quality, language) — the SAME fields already persisted in `provider_catalog.json` today, no new exposure. No stream URLs or credentials are ever in a `ProviderEntry`. Any catch logs only `e::class.simpleName`, never a message or path.
- **No regression / behavioral identity:** a `CatalogMatcher` reconstructed from a snapshot must return byte-identical `match()` / `copies()` results to one built from the same `entries`. All existing unit tests must stay green.
- **Backward-compatible construction:** `CatalogIndex`'s existing primary use `CatalogIndex { cat.entries() }` and `ServicesRepository`'s secondary constructor `CatalogIndex(entriesProvider)` must keep compiling and behaving exactly as today when no snapshot file is configured (tests pass `snapshotFile = null` implicitly via defaults). Snapshotting is OFF unless a `snapshotFile` is supplied.
- **Staleness is automatic, never manual:** the snapshot is valid only when its stored `(catalogStamp, appVersionCode, formatVersion)` all equal the current values. `ProviderCatalog.clear()` already deletes every file whose name starts with `provider_catalog.json`, so naming the snapshot `provider_catalog.json.index` means an account change removes it for free — do not break that.
- **Build under the existing lock stays single-flight:** the one-time build (and the snapshot write that follows it) runs inside `CatalogIndex`'s `Mutex`, so two callers never build at once. The snapshot *write* only happens on the slow build path (first-ever launch or after a refresh), never on the fast load path.

## Review Focus

- **Corrupt / truncated / short snapshot file** → `read` returns null and the caller rebuilds from entries; it never throws out of `matcher()`. (Task 1 tests a truncated file.)
- **Stale snapshot after a catalog refresh** → a new `fetchedAt` makes the stored stamp mismatch, so `matcher()`/`rebuild()` rebuild and overwrite the snapshot rather than serve old data. (Task 2 tests a changed stamp.)
- **App update with unchanged catalog** → `versionCode` in the header differs, so the snapshot is rebuilt once rather than loaded with possibly-changed matching logic. (Task 1 header test + Task 2 stamp test.)
- **Account change** → `ProviderCatalog.clear()` deletes `provider_catalog.json.index` along with the catalog; the next account never loads the previous account's index. (Task 2 asserts the snapshot path is covered by the clear filter.)
- **Entries never fetched when a valid snapshot exists** → loading the snapshot must not call the `entries` lambda at all (that is the whole point). (Task 2 proves it with an `entries` provider that throws/counts.)

---

### Task 1: Binary snapshot codec + CatalogMatcher snapshot support

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/data/CatalogMatcher.kt`
- Create: `app/src/main/java/com/nickesh/streamapp/data/CatalogSnapshot.kt`
- Test: `app/src/test/java/com/nickesh/streamapp/data/CatalogSnapshotTest.kt`

**Interfaces:**
- Consumes: `CatalogMatcher`, `ProviderEntry(id: Int, kind: Kind, rawName: String, tmdbId: Int?, year: String?, container: String?, quality: String?, language: String?)`, `Kind` (enum, use `ordinal`/`entries[ordinal]` or `name`).
- Produces (for Task 2):
  - `CatalogSnapshot.write(file: java.io.File, matcher: CatalogMatcher, catalogStamp: Long, appVersion: Int): Boolean` — writes atomically (temp file + rename), returns false on any `IOException` (no throw).
  - `CatalogSnapshot.read(file: java.io.File, catalogStamp: Long, appVersion: Int): CatalogMatcher?` — returns the reconstructed matcher only if the file's header magic, `FORMAT_VERSION`, `appVersion` and `catalogStamp` all match; otherwise null (also null on missing/corrupt/truncated file). Never throws.
  - `CatalogSnapshot.FORMAT_VERSION: Int` (start at 1; **bump whenever `CatalogMatcher`'s index-building or `normalize`/`NameTags` key logic changes**).

**Design notes for the implementer:**
- `CatalogMatcher` holds three private maps: `byId: Map<Pair<Kind,Int?>, List<ProviderEntry>>`, `byTitle: Map<Pair<Kind,String>, List<ProviderEntry>>`, `byRawName: Map<Pair<Kind,String>, List<ProviderEntry>>`. Add an `internal` secondary constructor (or `internal` factory `fromIndex(...)`) that takes these three maps and assigns them directly, and add `internal` read-only accessors (e.g. `internal val idIndex`, `internal val titleIndex`, `internal val rawNameIndex`) so `CatalogSnapshot` (same package) can read them for writing. Keep the existing `CatalogMatcher(entries: List<ProviderEntry>)` constructor and all public methods unchanged.
- Binary format (all via `DataOutputStream` on a `BufferedOutputStream`; de-duplicate `ProviderEntry` through one table so each entry is written once, then maps reference it by index):
  1. `writeInt(MAGIC)` (pick a constant), `writeInt(FORMAT_VERSION)`, `writeInt(appVersion)`, `writeLong(catalogStamp)`.
  2. Entry table: `writeInt(n)`, then each entry's fields. For nullable fields write a `writeBoolean(present)` flag then the value if present. `kind` as `writeInt(kind.ordinal)`. Strings via `writeUTF` — **note `writeUTF` caps at 65535 bytes**; guard against an over-long `rawName` by truncating or writing length+bytes manually if a title could exceed that (reasonable for titles, but handle defensively).
  3. Each map in turn (`byId`, then `byTitle`, then `byRawName`): `writeInt(mapSize)`, then per entry the key, then `writeInt(listSize)`, then each value's index into the entry table (`writeInt(idx)`). Key for `byId` = `writeInt(kind.ordinal)` + a present-flag + `writeInt(tmdbId)`; key for `byTitle`/`byRawName` = `writeInt(kind.ordinal)` + `writeUTF(string)`.
- `read` reverses it: validate header (return null on any mismatch), read the entry table into an `Array<ProviderEntry>`, then rebuild each map referencing `table[idx]`, then call the `internal` `CatalogMatcher` constructor/factory. Wrap the whole read in try/catch (`IOException`, `EOFException`) → null.
- The index table must preserve enough that the reconstructed maps are the same object-sharing structure the build produces; sharing the exact same `ProviderEntry` instances across maps via the table index is correct and desirable.

- [ ] **Step 1: Write failing tests** `CatalogSnapshotTest`:
  - `roundTripMatchesABuiltMatcher`: build `CatalogMatcher(entries)` from a fixture containing (a) an identified entry (tmdbId set), (b) two name-only entries sharing a cleaned title, (c) a name-only entry with a language prefix so it lands in `byRawName`; write to a temp file; `read` it back with the same stamp/appVersion; assert `read(...).match(summary)` equals the original `matcher.match(summary)` for each of several `TitleSummary` probes (by id and by name), and `copies(kind, tmdbId)` equal.
  - `readRejectsAStaleStamp`: write with stamp 100, `read(file, 200, appVersion)` → null.
  - `readRejectsAnOtherAppVersion`: write with appVersion 5, `read(file, stamp, 6)` → null.
  - `readRejectsATruncatedFile`: write, then truncate the file to half its length, `read` → null (no throw).
  - `readMissingFileIsNull`: `read` of a non-existent file → null.
  - `writeFailureReturnsFalseNotThrow`: `write` to a path whose parent does not exist → false.
- [ ] **Step 2: Run the tests, confirm they fail** (compile error / not-implemented).
  Run: `env JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest --tests "*CatalogSnapshotTest*"`
- [ ] **Step 3: Implement** the `internal` constructor/accessors on `CatalogMatcher` and `CatalogSnapshot` (`write`/`read`/`FORMAT_VERSION`) per the design notes.
- [ ] **Step 4: Run the tests, confirm they pass.**
- [ ] **Step 5: Commit** (stage the three named files only).

### Task 2: Wire CatalogIndex to load/save the snapshot

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/data/CatalogIndex.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/data/ProviderCatalog.kt`
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt`
- Test: `app/src/test/java/com/nickesh/streamapp/data/CatalogIndexTest.kt` (create if absent; otherwise add to it)

**Interfaces:**
- Consumes: `CatalogSnapshot.read/write` (Task 1), `ProviderCatalog`.
- Produces:
  - `ProviderCatalog.stamp(): Long?` — the catalog's `fetchedAt` (from the `provider_catalog.json.fetchedAt` sidecar, falling back to `file.lastModified()`, null when no catalog file). Factor out the shared read used by `ageMs()`.
  - `CatalogIndex.isReady(): Boolean` — true once a matcher is cached in memory.

**Design notes:**
- Give `CatalogIndex` three new optional, defaulted constructor params so every existing call site and test keeps working with snapshotting OFF:
  `class CatalogIndex(private val entries: suspend () -> List<ProviderEntry>, private val snapshotFile: java.io.File? = null, private val stamp: suspend () -> Long? = { null }, private val appVersion: Int = 0)`.
- `matcher()` (keep the single `Mutex`): `cached ?: run { loadSnapshot() ?: buildAndSave() }.also { cached = it }` where
  - `loadSnapshot()` = when `snapshotFile != null`, read the current `stamp()`; if non-null, `CatalogSnapshot.read(snapshotFile, stamp, appVersion)` (on `Dispatchers.IO`); null otherwise. **Must not call `entries()`.**
  - `buildAndSave()` = `val e = entries(); val m = index(e); if (snapshotFile != null) { val s = stamp(); if (s != null) CatalogSnapshot.write(snapshotFile, m, s, appVersion) }; m` (the write on `Dispatchers.IO`; read `stamp()` AFTER `entries()` because a first-ever `entries()` may fetch and write a fresh `fetchedAt`).
- `rebuild(entries)` (called by `RefreshViewModel` after `ProviderCatalog.refresh()` has written a new catalog + sidecar): after building `fresh` off-lock as today, also write the snapshot stamped with the current `stamp()` (so the next launch loads the refreshed index), then swap `cached` under the lock. A write failure is ignored.
- `isReady()` returns `cached != null` (no lock needed for a volatile-ish read; a plain read is acceptable here — document it).
- Wire in `MainActivity` where `catalogIndex` is constructed (around line 189): pass `snapshotFile = java.io.File(applicationContext.cacheDir, "provider_catalog.json.index")`, `stamp = { catalog.stamp() }`, `appVersion = BuildConfig.VERSION_CODE`.
- No change needed to `ProviderCatalog.clear()` — its filter `it.name.startsWith(CACHE_FILE)` (`CACHE_FILE = "provider_catalog.json"`) already matches `provider_catalog.json.index`. Add a one-line comment there noting the snapshot relies on this.

- [ ] **Step 1: Write failing tests** `CatalogIndexTest`:
  - `loadsFromSnapshotWithoutReadingEntries`: build a matcher from a fixture, write a snapshot to a temp file with stamp S and appVersion A; create a `CatalogIndex(entries = { error("entries must not be read") }, snapshotFile = temp, stamp = { S }, appVersion = A)`; `matcher()` succeeds and returns a matcher whose `match()` equals the fixture's — proving `entries` was never called.
  - `buildsAndWritesSnapshotWhenAbsent`: temp file does not exist; `CatalogIndex(entries = { fixture }, snapshotFile = temp, stamp = { S }, appVersion = A)`; first `matcher()` builds; assert the temp file now exists and a second, independent `CatalogIndex` with a throwing `entries` loads it.
  - `rebuildsWhenStampChanged`: snapshot written with stamp S; open a `CatalogIndex` whose `stamp = { S + 1 }` and a counting `entries` provider; `matcher()` calls `entries` once (snapshot rejected) and overwrites the file with the new stamp.
  - `snapshotDisabledWhenFileNull`: `CatalogIndex(entries = { fixture })` (defaults) behaves exactly as today — `matcher()` builds from entries, no file I/O.
  - A test (or assertion) that `ProviderCatalog.clear(dir)` deletes a `provider_catalog.json.index` file placed in `dir`.
- [ ] **Step 2: Run the tests, confirm they fail.**
  Run: `env JAVA_HOME=$(/usr/libexec/java_home -v 21) ./gradlew :app:testDebugUnitTest --tests "*CatalogIndexTest*"`
- [ ] **Step 3: Implement** `ProviderCatalog.stamp()`, the `CatalogIndex` snapshot wiring + `isReady()`, and the `MainActivity` construction.
- [ ] **Step 4: Run the tests, confirm they pass; then run the full suite** `:app:testDebugUnitTest` to confirm no regression.
- [ ] **Step 5: Commit** (stage the four named files only).

### Task 3: "Preparing your library…" feedback on watchlist-open

**Files:**
- Modify: `app/src/main/java/com/nickesh/streamapp/MainActivity.kt` (`openSaved`)
- Test: none beyond a manual note — this is a one-line UI affordance; `openSaved` has no unit harness. Keep the change minimal so it needs no new test. If a pure helper is extracted, test it.

**Design notes:**
- In `openSaved(summary)`, before launching the lookup: if `!catalogIndex.isReady()`, set the existing `savedNotice` to `"Preparing your library…"` so the user gets immediate feedback instead of a dead button while the first build / snapshot load runs. Leave the rest of `openSaved` unchanged (it still awaits `matcher()` and opens the title when ready; the existing "not on Home" guard and `openingSaved?.isActive` guard stay). Do not introduce a new notice channel — reuse `savedNotice`.
- Confirm `savedNotice` renders a visible transient pill/notice (it already drives one on the empty/error cases). If it does not render, this task is just the assignment; note that in the report.

- [ ] **Step 1:** Add the `isReady()` guard + `savedNotice` assignment in `openSaved`.
- [ ] **Step 2:** Build `:app:assembleDebug` to confirm it compiles.
- [ ] **Step 3: Commit** (stage `MainActivity.kt` only).
