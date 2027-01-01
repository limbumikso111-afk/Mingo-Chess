# Mingo Chess

Mingo Chess is an Android chess application built with Kotlin, Jetpack Compose,
Room, DataStore, and a native Stockfish 19 engine.

## Run locally

**Prerequisites:** Android Studio, JDK 21, and the Android SDK required by the
Gradle Android plugin (compileSdk 37, minSdk 24). The unit-test suite uses
Robolectric, which needs JDK 21 for SDK 36.

1. Open the project in Android Studio.
2. Create `.env` from `.env.example` and add the required `GEMINI_API_KEY`.
3. Build and install the `app` configuration.

## Stockfish 19 engine and external NNUE network

Mingo Chess uses genuine Stockfish 19 through UCI. It does not substitute fake
or heuristic engine moves when the native engine or neural network is
unavailable.

### Why the neural network is downloaded separately

The Stockfish 19 network (`nn-1a298aa575a0.nnue`) is about 94 MiB of data. Embedding
it in the APK made the release package roughly 100 MB larger. Instead, the APK ships
a small external-network Stockfish executable and downloads the network on demand
into app-private storage. The network is verified before Stockfish is allowed to
load or use it.

### Network asset details

| Item | Value |
| --- | --- |
| Download URL (single constant) | `StockfishNetworkConfig.DOWNLOAD_URL` = `https://github.com/limbumikso111-afk/mingo-files/releases/download/V1.0.0/nn-1a298aa575a0.nnue` |
| Guaranteed SHA-256 prefix | `1a298aa575a0` |
| File name | `nn-1a298aa575a0.nnue` |
| Server-reported size at release time | 98,511,183 bytes (measured; the app always reads the live size) |
| Final private storage | `filesDir/engine/nn-1a298aa575a0.nnue` |
| Temporary partial file | `filesDir/engine/nn-1a298aa575a0.nnue.part` |

The URL is kept in exactly one configuration constant:
`app/src/main/java/com/example/engine/stockfish/download/StockfishNetworkConfig.kt`.
The real release asset was downloaded during verification; its SHA-256 digest starts
with `1a298aa575a0`.

## Optional external data: openings, dialogue, tablebases, training

Beyond the NNUE network, these *optional* resources download on explicit user request
through the unified asset manager (`com.example.assets`):

| Resource | Contents | Verified source |
| --- | --- | --- |
| Opening database | 3,870 named ECO lines (a–e TSVs, CC0) merged with the app's 212 curated lines into an indexed local SQLite DB with transposition-aware lookups | lichess-org/chess-openings @ pinned commit |
| Bot dialogue pack | Full curated personality dialogue: 13 bots × 31 contextual triggers, 1,139 lines (embedded fallback covers the core triggers) | this repository (see tools/dialogue-pack) |
| Syzygy tablebases | WDL/DTZ `.rtbw`/`.rtbz` files; 3-4-5 packages (396 MB / 588 MB) and per-endgame 6-piece groups, with per-file digests from the server's own published manifest (retrieved remotely, verified, cached) | tablebase.lichess.ovh official mirror |
| Training – puzzles | PREPARED database package (CC0 source data): 6,217,718 puzzles, 552.5 MB download, install-only (no on-device conversion) | prepared by tools/training-db-prep from database.lichess.org |
| Training – master games | PREPARED database package (CC0 source data): 28,638 games, 28.2 MB download, install-only, with real opening statistics | prepared by tools/training-db-prep from database.lichess.org |

The training packages are PREPARED DATABASES: the expensive dataset conversion
(Lichess puzzle CSV + broadcast PGN → indexed SQLite) runs OFF-DEVICE in
[`tools/training-db-prep`](tools/training-db-prep), which compiles the app's own rules
engine for byte-identical position keys, builds the exact schema `TrainingRepository`
reads, validates integrity, gzip-compresses the result and emits the publishable
manifest (`asset-manifest.json`). The app installs the ready database (gunzip, schema
validate, merge, atomic promote) — no conversion code, no zstd dependency and no
doubled storage remain in the APK. Publishing the packages is a one-time step
documented in the tool's README (`AssetServerConfig.ASSET_PUBLISH_BASE` points at the
distribution release; a `REMOTE_MANIFEST_URL` configuration makes future updates ship
without an APK release).

### Download engine and Resource Manager (Phase 4)

Every download — optional packages and the NNUE network alike — runs through one
resumable engine (`com.example.assets.download.ResumableDownloader`): partial files
survive process death and resume from their last durably synced byte, `If-Range` /
ETag validators detect a changed remote file, `Retry-After` is honoured, redirects are
validated per hop (HTTPS only, approved hosts, no downgrade), and a file is promoted
only after its integrity policy passes (full SHA-256 for assets; the NNUE size + digest
prefix for the network). Transfers are scheduled by a process-wide engine (essential NNUE
first, bounded adaptive concurrency, per-file locks, storage reservations so concurrent
workers never assume the same free space). Installations are staged and atomic: a
corrupted archive or a failed update never destroys a working resource. The Resource
Manager (`More → Resource manager`) shows the overview, per-file download progress with
speed/ETA, a measured storage breakdown, download history and the user-controlled
download settings; optional packs are never downloaded without explicit approval.
Details: [`docs/PHASE4-DOWNLOAD-ENGINE-REPORT.md`](docs/PHASE4-DOWNLOAD-ENGINE-REPORT.md).

### Sound, haptics and the Resource Manager dashboard (overhaul)

Every sound is synthesised from first principles at 44.1 kHz (`ChessSoundSynthesizer`):
damped wooden strikes for moves and captures, inharmonic bells for check, promotion and
game start, soft pads for results, and quiet ticks for selection and interface taps. Fourteen
events cover piece selection, moves, captures, castling, promotion, queued premoves, refused
moves, check, checkmate, draws, resignation/time, game start, low time and interface taps.
One streaming `AudioTrack` mixes overlapping cues (`StreamingMixer`) with a soft-knee limiter,
so a capture and the check it delivers are heard together; interface cues are rate-limited.
Each event has its own switch and volume, grouped into *Moves & pieces*, *Game events* and
*Interface*, with previews and a reset. Saved settings from earlier versions load unchanged.
Haptics have independent switches for selection, moves, captures, promotions, check, invalid
moves and notifications.

The Resource Manager (`More → Resource manager`) is a download dashboard: a measured overview
(installed, free space, active and attention counts), essential resources with the network
rule and exact sizes, every active or paused transfer with stage, bytes, speed and remaining
time, a per-category storage breakdown with safe clean-up, plain-language explanations for
every download problem, download history and the download settings. Pausing keeps progress;
nothing shows 100 % before verification and installation have finished.

See [`docs/OVERHAUL_REPORT.md`](docs/OVERHAUL_REPORT.md) for the change log and verification.

Everything is downloaded by WorkManager into app-private storage, resumed via HTTP
Range when the server supports it, verified against **full SHA-256 digests** (the
Syzygy digests come from the server's own published manifest — retrieved over HTTPS
from the official mirror, cross-validated against the embedded verified copy and
cached for offline use; see `SyzygyManifestRemote`), and installed atomically so a
failed update always keeps the previous working data. Nothing optional is ever downloaded without an explicit tap; Wi-Fi-only
is the default; every size shown in the UI is a measured value, not an estimate.

See:

- `docs/ASSET_SOURCES.md` — every source, license and verification record.
- `docs/ASSET_ARCHITECTURE.md` — the download/verification/installation architecture.
- `docs/APK_SIZE_REPORT.md` — the APK size audit and before/after report.

At startup a **single unified resource screen** covers the essential NNUE dependency
plus every optional package (no dialog spam). The full manager lives under
More → Downloads & resources (or Settings → Downloads & resources): engine status,
opening database, tablebase packages with the 6-piece group browser, training packs,
storage accounting, per-asset verification, deletion with confirmation and the
download history. Deleting optional data never touches saved games, settings or
training progress.

Chess play, Game Review and Deep Analysis all work without any optional asset;
the external opening database enriches opening recognition (full ECO names, book
continuations, real statistics when the games pack is installed), and installed
tablebases make Stockfish probe exact endgame results, surfaced only when the engine
reports actual tablebase hits.

### Download and verification flow

1. WorkManager (`StockfishNetworkDownloadWorker`) runs the unique work
   `stockfish-19-nnue-download` with the constraint that matches the chosen mode:
   **Wi-Fi only** uses `NetworkType.UNMETERED`; **Any network** uses
   `NetworkType.CONNECTED`.
2. The downloader (`StockfishNetworkDownloader`) reads the server-reported size
   (`HEAD`, falling back to a one-byte ranged `GET`), then checks available free
   space in the private storage directory plus a 16 MiB safety margin.
3. Data is appended to the `.part` file. Range requests resume interrupted downloads.
   The `Content-Range` start/end/total is validated before any byte is appended. If a
   server ignores `Range` and answers `200`, the partial file is restarted from zero
   so data can never be duplicated. Redirects, HTTP 416, 408, 429, 5xx, timeouts and
   truncated streams are handled; retries are capped at 5 attempts and the partial file
   is kept when the failure is recoverable.
4. Writes are flushed and `fsync`ed at checkpoints. After the stream ends, the actual
   byte count must equal the server-reported size.
5. The SHA-256 digest of the `.part` file must begin with `1a298aa575a0`.
6. Only then is the file atomically renamed to the final `.nnue` name in the same
   directory. A corrupt download is discarded and never shown as valid. An existing
   valid network is never deleted by a failed download.

Failure states shown in the UI: incorrect hash, unexpected size, missing network,
insufficient storage, invalid HTTP response, interrupted connection, invalid partial
download and failed rename. Every state (`CHECKING`, `NETWORK_NOT_INSTALLED`,
`WAITING_FOR_WIFI`, `WAITING_FOR_NETWORK`, `CHECKING_STORAGE`, `DOWNLOADING`,
`RESUMING`, `VERIFYING`, `READY`, `FAILED`, `INSUFFICIENT_STORAGE`) is visible in the
Settings card. Progress never shows 100% before checksum verification succeeds.

### Stockfish UCI initialization

`StockfishUciEngine` follows this order on every start and every automatic restart:

1. Confirm the native executable exists.
2. Confirm the neural network exists, is non-empty and passes the SHA-256 prefix check.
   A missing or unverified network stops startup.
3. Launch Stockfish.
4. Send `uci` and wait for `uciok`.
5. Confirm Stockfish advertises the string-valued `EvalFile` option.
6. Send `setoption name EvalFile value <absolute path>`.
7. Send `isready` and wait for `readyok`.
8. Only then mark the engine `READY` and allow searches.

There is no fallback to an embedded network. Initialization failures, timeouts,
missing options, invalid paths and native crashes return clean errors.

### Engine readiness in the app

`StockfishNetworkManager.state` / `isReady` is the single readiness source of truth.

- Before the network is verified, bot games cannot start, engine analysis requests
  are blocked, and no substitute or heuristic bot move is generated. The UI shows an
  informative unavailable state instead.
- `EngineSearchCoordinator` also checks readiness, so no engine entry point can bypass
  the gate.
- Human vs human games, online multiplayer, rules validation, saves, clocks, profiles,
  chat, settings and all other non-engine features stay available.
- After a successful download the same running app enables bots and analysis without a
  reinstall.

### Storage and app updates

The verified network is stored in `filesDir` (not `cacheDir`). Android keeps
`filesDir` across normal in-place app updates, so the network is not downloaded again.
On startup the app only verifies the existing file; it never deletes a valid network
or schedules a new download by itself. Uninstalling the app or clearing app data does
remove the private file, and the network must be downloaded again. The package name
(`com.aistudio.mingochess.qxmrkb`) and storage location are unchanged.

### Native Android engine build

The APK targets `arm64-v8a` only. `libstockfish.so` is built from the included
Stockfish source with Android NDK r27c or later (API 24 by default, matching `minSdk`):

```bash
export ANDROID_NDK_HOME=/path/to/android-ndk-r27c
./scripts/build_stockfish_android.sh
```

The script is independent of the working directory and repeatable. It builds
`ARCH=arm64-universal`, which links two slices into one executable:

- `armv8` baseline (`-DARCH=armv8`, plain ARMv8);
- `armv8-dotprod` (`-march=armv8.2-a+dotprod -DUSE_NEON_DOTPROD`).

The entry point (`third_party/stockfish/src/universal/entry_arm64.cpp`) reads
`AT_HWCAP` and dispatches to the dot-product slice only when `HWCAP_ASIMDDP` is set.
Both slices are compiled with `NNUE_EMBEDDING_OFF=yes`, `optimize=yes`, `debug=no`
(`-O3 -DNDEBUG`, no debug info). The script greps the actual compile commands for every
slice to verify those flags, strips the binary with `llvm-strip --strip-unneeded`, and
writes it to:

`app/src/main/jniLibs/arm64-v8a/libstockfish.so`

The script also rejects the output if it is AArch64, has debug sections, is larger than
20 MB (guard against an embedded network), or lacks the `EvalFile` option or the
dot-product slice. Release build measured result: **2,190,760 bytes** (stripped,
statically linked, no embedded NNUE data). See
[`third_party/stockfish/ANDROID_BUILD.md`](third_party/stockfish/ANDROID_BUILD.md) for
the exact source changes and verification commands.

### Engine integration files

- UCI adapter: `app/src/main/java/com/example/engine/stockfish/StockfishUciEngine.kt`
- Network downloader and state: `app/src/main/java/com/example/engine/stockfish/download/`
- UI card: `app/src/main/java/com/example/ui/components/StockfishNetworkCard.kt`
- Search coordinator: `app/src/main/java/com/example/engine/EngineSearchCoordinator.kt`
- Container wiring: `app/src/main/java/com/example/core/AppContainer.kt`
- Rules: `app/src/main/java/com/example/chess/Position.kt` remains authoritative;
  returned engine moves are checked against legal moves.

### Tests

Run the complete unit-test suite and lint:

```bash
./gradlew :app:testDebugUnitTest :app:lintDebug
```

Host-side native engine tests need a genuine Stockfish binary. The tests use the
external-network build when a verified network is supplied:

```bash
export MINGO_STOCKFISH_BINARY=/path/to/stockfish
export MINGO_STOCKFISH_NETWORK=/path/to/nn-1a298aa575a0.nnue
./gradlew :app:testDebugUnitTest
```

The desktop binary can be built from the same source for tests:

```bash
make -C third_party/stockfish/src -j4 ARCH=x86-64 COMP=gcc \
  NNUE_EMBEDDING_OFF=yes build
```

Engine tests are skipped when no binary/network is configured. Automated test groups:

- `StockfishNetworkDownloaderTest`: fresh download, SHA-256 prefix success/failure,
  Range resume, server ignoring Range, invalid `Content-Range`, unexpected size,
  HTTP 416/429/5xx, timeout, redirects, truncated stream, insufficient storage.
- `StockfishNetworkWorkerTest`: WorkManager worker success, resume, retry exhaustion,
  insufficient storage, checksum rejection and Wi-Fi wait.
- `StockfishNetworkManagerTest`: not-installed state, invalid file removal, verified
  file surviving process recreation, partial retention, Wi-Fi/Any network constraints.
- `StockfishExternalNetworkTest`: UCI handshake, `EvalFile` advertisement, external
  path accepted, search works, missing/unverified network blocks startup, restart
  reloads the network, missing `EvalFile` option, timeout, missing binary.
- `StockfishEngineReadinessIntegrationTest`: bots/analysis blocked before
  verification, local human vs human play works, verified network enables bots, file
  survives an update-style process recreation.
- `EngineReadinessGateTest`: coordinator refuses bot/analysis requests without
  producing substitute moves.

Device-only checks not covered by JVM/Robolectric tests: real Android process
installation, real WorkManager persistence across device process death, a physical
app update over an installed APK, and running the arm64 native binary on a real
ARM64 device or emulator. The arm64 binary's UCI path, flags, sections and size were
verified on the host; a local Android device/emulator was not available.

### Release APK

```bash
export KEYSTORE_PATH=/path/to/upload-key.jks
export STORE_PASSWORD=...
export KEY_PASSWORD=...
./gradlew :app:assembleRelease
```

The release build keeps minify/shrink enabled, `arm64-v8a` only, and legacy native
library extraction so `libstockfish.so` is executable. Output:
`app/build/outputs/apk/release/app-release.apk`.

Stockfish is GPL-3.0-or-later. See [NOTICE](NOTICE), `third_party/stockfish/Copying.txt`,
and the complete corresponding source under `third_party/stockfish/`.

## Signing and credentials

Signing credentials are **local-only files and are never distributed** — not in
the source ZIP built by `scripts/package_source.sh`, and not in version
control (see `.gitignore`). Nothing in this repository contains passwords or
keystore contents; the Gradle build reads everything from the environment:

| File | Where it lives | How the build uses it |
| --- | --- | --- |
| `my-upload-key.jks` | the owner's machine only (never committed/packaged) | release signing via `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD` env vars |
| `debug.keystore` | local, regenerable | debug builds (standard `androiddebugkey` / `android` credentials) |
| `.env` | local, created from `.env.example` | `secrets` Gradle plugin (`GEMINI_API_KEY` etc.) |
| `app/google-services.json` | local, re-downloadable from Firebase Console | Google Sign-In resources; the build passes through with a warning when absent |

Secure local release signing:

```bash
export KEYSTORE_PATH=/path/to/my-upload-key.jks
export STORE_PASSWORD=...      # never put these in files inside the repo
export KEY_PASSWORD=...
./gradlew :app:assembleRelease
```

The release key is the application's update identity: keep the owner's
existing `my-upload-key.jks` safe, do not regenerate it, and do not commit it.
If `debug.keystore` is missing (fresh clone), regenerate a local one with the
standard Android debug identity:

```bash
keytool -genkeypair -v -keystore debug.keystore -storepass android \
  -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 \
  -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
```

## Source packaging and distribution

`scripts/package_source.sh` builds the distributable archives from the working
tree **without deleting or modifying any local file**:

```bash
scripts/package_source.sh           # writes ./dist/mingo-chess-source-<date>.zip
                                     #   and ./dist/mingo-chess-design-reference-<date>.zip
```

The source archive excludes Stockfish native build outputs (`*.o`, `*.d`,
`.depend`, the host `stockfish` executable, `.build_*`, `temp_builds/`,
profiler data — all rebuilt by `scripts/build_stockfish_android.sh`), the UI
design-reference screenshots, all signing keystores, `.env`, local
IDE/build metadata — and nothing else. After zipping, the script inspects the
actual archive contents and fails the run if any forbidden file is present or
any required file (including `libstockfish.so`, verified by SHA-256 against
`third_party/stockfish/binary-manifest.properties`) is missing, and prints an
included/excluded file report with the final archive sizes.

The UI screenshots are renders of the shipped composables produced by
`DesignScreenshotTest` (Robolectric, real Skia graphics). They are shipped in
the separate design-reference archive to keep the source ZIP small, and are
regenerable at any time:

```bash
./gradlew :app:testDebugUnitTest --tests "com.example.ui.DesignScreenshotTest"
```

## Prepared data packages (Phase 2 externalization)

Four kinds of static data left the APK or left the device's job list:

1. **Training databases** — the Lichess puzzle/broadcast conversions moved
   off-device to [`tools/training-db-prep`](tools/training-db-prep); the app
   installs the ready-made gzip-compressed SQLite packages
   (`mingo-training-puzzles.db.gz`, `mingo-training-games.db.gz`) through the
   same verified download pipeline and a lightweight installer
   (`TrainingPackageInstaller`: gunzip → schema-validate → merge the other
   package's tables → atomic promote). The `aircompressor` (zstd) dependency and
   the on-device `TrainingDbBuilder` were removed from the app; the tool owns
   the conversion (including the multi-frame zstd walker the December 2026
   export actually requires).
2. **Bot dialogue** — the 88.5 KB of curated personality dialogue became the
   optional "Bot Dialogue Pack" (built by [`tools/dialogue-pack`](tools/dialogue-pack)
   from per-bot JSON sources). `BotDialogueStore` loads one personality's file
   lazily on a background dispatcher when a game against that bot starts and
   caches it; the embedded fallback keeps every bot's core voice before (or
   without) the pack, and dialogue keeps working fully offline once installed.
3. **Syzygy manifests** — the three full official manifest copies (528 KB) became
   one compact verified subset (88 KB: all 3-4-5 and 6-piece files, 7-piece
   entries the app never offered excluded) plus a remote refresh:
   `SyzygyManifestRemote` retrieves the server's own published manifests over
   HTTPS, cross-validates them against the embedded copy, caches the verified
   result in app-private storage and serves it offline. Package sizes and
   storage requirements always come from the verified manifest in use.
4. **Opening knowledge merge** — the built opening database now merges the app's
   own 212 curated lines into the downloaded lichess ECO lines (deduplicated by
   exact move sequence), so the Opening Explorer serves both datasets; the
   built-in recognizer (raw lines + strategic knowledge + OpeningBook) stays
   embedded because opening recognition, bot play and offline behavior must
   never depend on optional data.

**Publishing the prepared packages** (one-time, exact steps in the
tools/training-db-prep README): run the tool, publish the produced files as a
release in the distribution repository (`ASSET_PUBLISH_BASE`,
`…/releases/download/V1.1.0/…`), and optionally point
`AssetServerConfig.REMOTE_MANIFEST_URL` at the emitted `asset-manifest.json` so
future data updates ship without an APK release. Until the packages are
published their downloads fail with the standard download error; nothing that
does not need the optional pack regresses.
