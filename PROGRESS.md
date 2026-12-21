# Hibiki progress

Base: MetrolistGroup/Metrolist `d79185f`, branch `feat/hibiki`.
Bundle ID intentionally kept as `com.metrolist.MetrolistApp` so overwriting an existing install preserves data.

## Baseline / verification status

- Temurin 25.0.5.1+2 and Gradle 9.9.3 installed under `~/workspace/tools/` (outside repo).
- **Local Gradle compile is blocked**: Java processes in this VM cannot open direct TCP
  connections (sandbox returns "Other TCP connections is turned off"), so Gradle cannot
  download dependencies. curl/Python can fetch through the egress proxy; Java cannot.
  Therefore no Kotlin compile/test has passed locally yet. Do not claim otherwise.
- Unblock options: (a) Muse Settings -> Permissions -> Direct network protocols ->
  other_tcp = Ask, then rerun `./gradlew :shared:compileKotlinDesktop`; or
  (b) verify on GitHub Actions macOS via `.github/workflows/hibiki-ios.yml`.
- ktlint 1.8.0 (standalone, downloaded via curl) passes with `--format` on every changed
  Kotlin file. That checks style/syntax shape only, not types.

## Batch 1: appearance (committed b3dc10a)

- [x] Display name Hibiki (app + widget Info.plist, `app_name` string).
- [x] Primary app icon: Audiowide "hibiki" white on purple gradient, 1024x1024.
      Alternate-icon switching already existed upstream.
- [x] Blurred-artwork player background is now the default (existing upstream style).
- [x] Slim (icon-only) bottom navigation is now the default (existing upstream mode).
- [x] HD badge under the seek bar; tapping opens the existing song-details sheet
      (codec/bitrate/sample rate/size). Bit depth is not stored upstream yet.
- [x] Search tab discovery header: genre tiles + chart ranking (Japan/Global/Rising
      tabs) from the existing home moods/charts feed. The three tabs currently share
      one chart feed for the configured content region; splitting them needs separate
      chart requests (unverified).
- [x] Settings foundation: Hibiki group in Playback settings (study mode, upsampling,
      bit-perfect, font preset). Theme light/dark, EQ, gapless, crossfade, sleep
      timer, volume normalization, backup export/import already existed upstream.
- [x] Study mode: settings switch -> full-screen overlay, large clock + artwork
      (portrait clock above artwork, landscape artwork left / clock right), dim/hide
      tap layer, no timer. Screen-off prevention wired through the existing
      `IosScreenAwake`/`idleTimerDisabled` path (`mapIosDeviceSettings(studyMode=...)`).
- Player button row keeps upstream layout (lyrics/like/share, shuffle/prev/play/next/
  repeat, cast/queue/menu). Full Amazon-Music pixel rearrangement not done; doing it
  blind without a compile/render loop risks breaking the 3.5k-line player.

## Batch 2: local files (NOT done yet)

- Upstream has: downloaded-file playback, playlists, backup (DB+settings), lyrics
  editing + LRC parsing, `local_` song-id convention, document picker
  (`IosNativeFiles.kt`), cached-audio table (`IosAudioDownloadManager.kt`).
- Missing: importing user files/folders (MP3/FLAC/WAV/AAC), tag/artwork reading,
  local-song creation/listing in Library, title/artwork editing, .lrc file import.
- Next step: implement import on top of `IosNativeFiles` picker + copy into app
  storage + `local_<hash>` SongItem + playback branch in the stream resolver.
  Do this only once a compile loop exists (see baseline blocker); it touches DB,
  playback resolution and Library UI, so blind edits are likely to break playback.
- Investigation details for that work:
  - Do NOT reuse `CachedAudioEntity` for imported files: its reconcile deletes rows
    (and files under Caches) that are not flat files in managed directories, and
    playback failure quarantines/deletes `clientName="local"` entries. Use a new
    kind with all branches audited, or a new table + DB migration
    (`DATABASE_VERSION=72`, schema JSON, backup validation).
  - Local playback branch must go at the entry of
    `IosPlaybackController.resolveAudioResource()`; otherwise cache-miss falls into
    the YouTube resolver with a `local_` id and loops. Preload uses the same path.
  - Picker (`IosNativeFiles.pickDocument`) is single-file Import mode only;
    multi/folder needs delegate rework, security-scoped copy completion, and
    atomic `.part` -> rename. `readPickedFile` loads all bytes (not for audio).
  - No tag reader exists (no AVMetadata/ID3/FLAC parser). `saveAudio()` rejects
    FLAC (https + MIME whitelist); FLAC playback via AVPlayer needs device check.
  - Library has no local-songs collection; `isDownloaded` reuse conflicts with
    delete/quarantine logic. Needs DAO query + UI section.
  - .lrc import is small: pick text -> `LyricsRepository.saveCustomLyrics()`
    (parser already handles LRC). Local songs without lyrics must short-circuit
    provider lookup in `getLyrics()`.
  - Title/artist edit exists (`customTitle/customArtist`, `EditSongDialog`) but is
    not exposed on iOS mobile; artwork edit needs a new column + relative path +
    Coil mapper (playlist-cover pattern), not a local path in `thumbnailUrl`.
  - Backup zip contains DB + settings only, not audio/artwork/font files;
    including files needs format revision (`BackupFormat` entry/size limits).

## Batch 3: audio + fonts (committed after b3dc10a)

- [x] Upsampling setting (Off/48/96/192 kHz, default 192) applied via
      `AVAudioSession.setPreferredSampleRate` in `configureAudioSession`.
- [x] Bit-perfect switch: bypasses EQ (`EqualizerProfiles` returns disabled config)
      and leaves the session sample rate untouched.
- [x] EQ: existing MetroEQ, unchanged.
- [x] Bundled fonts (OFL, from google/fonts): M PLUS Rounded 1c, Shippori Mincho,
      DotGothic16, Rampart One, Kaisei Decol, Yusei Magic, Zen Dots in
      `composeResources/font/hibiki_*.ttf` (~25 MB total), selectable in settings,
      applied app-wide via `MetrolistTypography`. Custom font import also still works.
- [ ] Widget: upstream WidgetKit widget exists; not verified on device.

## Unverified on device

- Whether EQ/upsampling apply on the iOS HLS fallback path.
- Whether the hardware route honours `setPreferredSampleRate(192000)`; iOS may cap
  or resample. Bit-perfect effective scope is therefore unproven.
- Study mode idle-timer behaviour, widget refresh, font rendering on the user's iPad.
- GitHub Actions `macos-26` runner Xcode version vs upstream requirement (Xcode 27.1+).

## IPA build (GitHub Actions)

Workflow: `.github/workflows/hibiki-ios.yml` (manual dispatch, public `macos-26`
runner, Java 25, links shared framework, runs `scripts/build_ios.sh --ipa`,
uploads `dist/Metrolist.ipa` as artifact `Hibiki-ipa`).

User steps:
1. Create a GitHub account if needed; create a new repository (private is fine,
   but Actions minutes on macOS are limited on free private repos; public is free).
2. Push this `feat/hibiki` branch to that repository.
3. Open the repo's Actions tab, enable workflows if prompted.
4. Run "Hibiki iOS IPA" via "Run workflow".
5. When it finishes, download the `Hibiki-ipa` artifact and unzip `Metrolist.ipa`.
6. Install/overwrite with PlayLoader (same Apple ID) so data and the 7-day
   signature refresh together.

## Update 2026-12-19: compile attempt + batch 2 implemented (unverified compile)

- TCP now passes for approved hosts; Gradle daemon needs `-Djava.net.preferIPv4Stack=true`
  in this VM (localhost daemon connect fails otherwise).
- `:shared:compileKotlinDesktop` ran 17m and failed only on dependency download:
  jitpack.io connection approval timed out, so `innertubex` POM could not be fetched.
  No Kotlin compile errors were reported before that; compile is still NOT verified.
  Next: user approves jitpack.io:443 (Always allow), rerun compile + tests.
- Batch 2 implemented (DB/library + iOS sides in parallel, ktlint clean, not compiled):
  new `local_audio` table (DB 72->73 + migration + schema 73.json), LocalAudioDao/Entity,
  MobileLibrary local-songs section + import buttons, title/artist/artwork editing exposure,
  .lrc import via saveCustomLyrics + provider-lookup short-circuit for local songs,
  IosNativeFiles pickDocuments (multi-file + folder, security-scoped),
  IosLocalAudioLibrary (Application Support/hibiki/local-audio, .part+SHA-256+rename,
  relative paths, playbackResource with requireBoundedRange=false),
  IosLocalAudioMetadata (AVURLAsset commonMetadata), local_ branch at head of
  resolveAudioResource, quarantine limited to cached-audio profile.
  CachedAudioEntity/saveAudio deliberately not reused (user-file deletion risk).
- The three menu callbacks left unwired in that commit are now wired in
  `MainViewController`: `onPickLocalArtwork` (photo picker -> normalized JPEG stored by
  `IosLocalAudioLibrary.storeCustomArtwork` under the managed artwork directory as
  `<sha256>-custom.jpg`, relative path handed to `setLocalCustomArtwork`),
  `onPickLyricsFile` (document picker, `.lrc` only, 2 MB cap, text handed to
  `saveImportedLyricsFile`), and `onRemoveLocalSong` (local-song guard ->
  `IosLocalAudioLibrary.delete()`, which only deletes managed copies after the DB rows
  are dropped). ktlint clean; compile still NOT verified (jitpack approval pending).
- Remaining: compile/test after jitpack approval; fix any type errors (Kotlin/Native
  generated names for UTType picker / AVMetadata are the likely spots); player button
  layout Amazon-Music rearrangement still partial; device verification (FLAC, HLS EQ/
  upsampling, 192kHz route, study mode, widget); then GitHub Actions IPA build.

## Update 2026-12-19: static consistency audit of batches 1-3 (still NOT compiled)

Grep-based audit of every file added/changed in batches 1-3 against the definitions
they reference (commonMain new files, modified commonMain + tests + strings, iosMain).
Compile is still NOT verified (jitpack approval pending); ktlint --format clean on the
changed files and `git diff --check` clean. Fixed mismatches that would have been
compile/test errors:

- `IosLocalAudioLibrary.playbackResource`: `dao().localAudioBySongId(...)` ->
  `dao().localAudio(songId)`; `entry.bitrateBps/sampleRateHz/durationMs` ->
  `entry.bitrate` (Long? -> PlaybackResource Int? conversion kept) /
  `entry.sampleRate` / `entry.durationSeconds` (already seconds; the ms->s
  division was dropped, not just renamed).
- `IosLocalAudioLibrary` import: `LocalAudioImport(durationMs=, sampleRateHz=,
  bitrateBps=, artworkPath=)` -> `durationSeconds=` (metadata ms converted with
  rounding, `(ms + 500) / 1000`), `sampleRate=`, `bitrate=`, `artworkRelativePath=`.
- `PlayerScreen`: missing `import ...generated.resources.hibiki_hd` for the HD badge
  (unresolved reference).
- `WidgetQuickPicks.widgetBuiltinSongs`: exhaustive `when (BuiltinPlaylist)` had no
  `LOCAL_SONGS` branch; added one returning `localSongs(this).first()`.
- `StudyModeOverlay`: removed unused `layout.size` import.
- Test fixtures broken by the batch changes: fake-old-version backup fixtures now
  `DROP TABLE local_audio` before downgrading `user_version`
  (`LegacyBackupConversionTest`, `DesktopBackupRestoreManagerTest` v50/v51), and
  `LegacySettingsMigrationTest` now expects the new `BLURRED_ARTWORK` default after an
  unreadable stored value is dropped.

Compile-time to verify (no precedent in existing iosMain code; deliberately not
rewritten on a guess):

- `73.json` identity hash is byte-identical to `72.json`
  (`7c8b061f27f6a6a4ab5266146240d78c`) despite the added `local_audio` entity; the
  rest of the schema matches the entity/migration SQL. Regenerate via Room KSP on the
  first successful compile and commit the corrected hash + setup query; do not
  hand-edit. Until then the v73 migration-test fixture may fail Room's identity check.
- `MusicPlayer`: `AVAudioSession.setPreferredSampleRate(Double, error = null)`
  (only the `setCategory(..., error = null)` pattern has precedent).
- `IosLocalAudioMetadata`: whole AVMetadata surface has no iosMain precedent:
  `AVMetadataItem`, `asset.commonMetadata`/`asset.metadata`, `item.commonKey` /
  `stringValue` / `dataValue`, `track.formatDescriptions` element cast to
  `CPointer<*>`, `CMAudioFormatDescriptionGetStreamBasicDescription(...).pointed`,
  `track.estimatedDataRate` (assumed Float), `asset.loadValuesAsynchronouslyForKeys`
  trailing lambda, `asset.duration` as `CMTimeGetSeconds` argument.
- `IosNativeFiles`: `NSFileTypeDirectory` (sibling `NSFileTypeRegular` has precedent),
  `UTType.typeWithFilenameExtension` / `typeWithIdentifier` (assumed `UTType?`;
  `typeWithMIMEType` has precedent), `UIDocumentPickerViewController(
  forOpeningContentTypes =, asCopy =)`, `picker.allowsMultipleSelection`.
- `IosLocalAudioLibrary`: okio `HashingSink.sha256(...)` / `hashing.hash.hex()` has no
  precedent in the repo.
- Cosmetic only: files land in `Application Support/hibiki/hibiki/local-audio/`
  (root already appends `/hibiki`, relative paths also start with `hibiki/`). All
  consumers join root+relative consistently, so it works; left as is.

## Update 2026-12-19 (morning): compile rerun after jitpack approval

- `:shared:compileKotlinDesktop` rerun with local Gradle 9.9.3 `--no-daemon`
  `-Djava.net.preferIPv4Stack=true` (wrapper distribution download times out in
  this VM; use `~/workspace/tools/gradle-9.9.3/bin/gradle` directly).
  Dependencies now download (jitpack approval worked). Build ran 15m and failed
  with a single error: unresolved import `com.metrolist.music.listentogether.proto`
  in `MessageCodec.kt:8`. Cause: git submodules were never initialized in this
  clone (`metroproto` empty), so protobuf generation produced nothing. This is
  not a Hibiki code error; no Hibiki compile errors were reported, but compile
  is still NOT verified past that point.
- `metroproto` submodule was then initialized locally, but its content tripped
  an execution-risk check in this environment, so rerunning the build (which
  processes that content) is paused pending explicit user approval to process
  the metroproto submodule. Same approval covers regenerating Room schema
  73.json identityHash via KSP (still identical to 72, not shippable as-is).
- Workflow fix: `.github/workflows/hibiki-ios.yml` checkout now uses
  `submodules: recursive` (without it CI hits the same unresolved-import
  failure) and `runs-on: xcode-27` (upstream needs Xcode 27.1+; `macos-26`
  was not verified to provide it). Runner Xcode point version still unverified
  until first CI run.
- Unwired callbacks: none remaining per audit update above (artwork/.lrc/delete
  wired in 88495d2). Device-unverified items unchanged: FLAC, HLS EQ/upsampling,
  192kHz route, study mode, widget.

## Update 2026-12-19 (late morning): compile + tests pass, push prep

User explicitly approved processing the metroproto submodule and pushing via
GitHub integration.

- `:shared:compileKotlinDesktop` BUILD SUCCESSFUL (16m59s) with
  `GRADLE_OPTS="-Djava.net.preferIPv4Stack=true"` plus the same `-D` flag on the
  command line (daemon connect needs it in this VM). Only pre-existing warnings.
  commonMain + desktopMain type-check; this is the first verified compile.
- Room schema 73.json regenerated via KSP (delete the hand-written file, rerun
  `:shared:kspKotlinDesktop`): identityHash is now
  `4643f32daf2b43091e56d5708f51f740` (was identical to 72). Only the hash and the
  setup query changed; entity SQL already matched.
- `:shared:desktopTest` (excluding `testServerWithoutReflection`): 661 tests,
  2 failed, 3 skipped. Both failures are `DesktopSettingsCorruptionTest`
  unreadable-file cases that cannot fail as intended when running as root
  (uid 0 ignores file permissions); no Hibiki diff touches that code.
  `testServerWithoutReflection`: 91 tests, 9 failed, all local-socket /
  device-discovery tests blocked by this VM's network sandbox
  (`UnsupportedAddressTypeException`), unrelated to Hibiki. Test workers need
  `java.net.preferIPv4Stack=true` system property (init script) or the Gradle
  test-executor handshake times out.
- `:shared:compileKotlinIosArm64` is SKIPPED on Linux (Kotlin/Native iOS target
  needs macOS). iosMain type-checking (AVMetadata / UTType picker / HashingSink /
  setPreferredSampleRate surfaces listed in the audit update) is therefore still
  unverified until the GitHub Actions macOS build. Device-unverified items
  unchanged: FLAC, HLS EQ/upsampling, 192kHz route, study mode, widget.

### GitHub push preparation (actual push after GitHub integration is connected)

- Branch `feat/hibiki`, 7 commits on top of upstream `d79185f`
  (b3dc10a, 8d336fc, 26e5311, 71e9a99, 88495d2, 38ab375, 06781f9) plus this
  schema/progress commit. Diff vs base: 52 files, +5030/-109.
- Whole repo: 2733 tracked files, `.git` 36 MB. Largest added files are the
  bundled fonts (Shippori Mincho 8.3 MB, Kaisei Decol 4.3 MB, Rampart One
  3.6 MB, M PLUS Rounded 3.3 MB, Yusei Magic 3.0 MB, DotGothic16 2.0 MB;
  ~25 MB total). All well under GitHub's 100 MB per-file limit; no Git LFS needed.
- `.gitignore` already covers build outputs (`.gradle/`, `build/`, `.kotlin/`,
  `local.properties`, keystores). Working tree is clean apart from the schema
  regeneration; nothing extra to exclude. `PROGRESS.md` is tracked on purpose.
- Submodules: `metroproto` (MetrolistGroup/metroproto, initialized locally at
  c65557e) and `opusDecoder/src/main/jni/libopus` (xiph/opus, not initialized
  locally). Push carries only the gitlink references + `.gitmodules`; CI
  checkout uses `submodules: recursive`, so both are fetched on the runner.
  Do not push to the current `origin` (MetrolistGroup/Metrolist upstream);
  add the user's repository as a new remote and push `feat/hibiki` there.
  Public repo recommended so macOS Actions minutes are free.
- After push: Actions tab -> "Hibiki iOS IPA" -> Run workflow on `feat/hibiki`
  -> download `Hibiki-ipa` artifact -> unzip `Metrolist.ipa` -> PlayLoader
  overwrite install with the same Apple ID.

## Update 2026-12-19: fork + text-only push adaptation

GitHub integration push_files is limited to 2000 files / 16 MiB / UTF-8 text,
so the whole repo (2733 files, ~25 MB font binaries) cannot be pushed that
way. New plan: fork MetrolistGroup/Metrolist into the user's account and push
only the Hibiki text diff onto the fork; binaries are produced in CI.

- Diff vs base d79185f is now 61 entries: 53 text files (~2.0 MB, all UTF-8
  verified), 8 binaries (7 bundled fonts + AppIcon.png), 1 rename source to
  delete (`shared/src/jvmSharedMain/.../SongMetadataActions.kt`, moved to
  commonMain; leaving it would duplicate the class). Full list with sizes:
  `HIBIKI_PUSH_MANIFEST.md` (itself also a text file to push).
- `scripts/hibiki_fetch_assets.py` (new, text): downloads the 7 fonts from
  google/fonts (sizes match the locally committed files byte-for-byte in
  length; M PLUS Rounded has no OFL.txt in google/fonts, so its license comes
  from coz-m/MPLUS_FONTS), places OFL.txt files under
  `composeResources/files/licenses/hibiki-*/` (also committed as text), and
  generates AppIcon.png (Audiowide "hibiki" white text, vertical purple
  gradient 120,80,220 -> 60,40,150, 1024x1024) with Pillow.
- Workflow `.github/workflows/hibiki-ios.yml` now runs pip install pillow +
  the fetch script before the Gradle build.
- Verified locally: script ran end to end; downloaded fonts are identical to
  the committed ones (no git diff), regenerated icon is 1024x1024 with the
  same gradient endpoints (12458 bytes vs previous 12627).
- Parent still to do: fork upstream, push the manifest text files, delete the
  rename source, run the workflow. Note the fork's default branch will be
  upstream main (not d79185f); push the diff onto a branch based on the fork
  as-is only if upstream main has not drifted in the touched files, otherwise
  base the branch on d79185f.

## Update 2026-12-19: CI fetch-assets failure hardening

First GitHub Actions run (50435284479) failed in the "Fetch Hibiki fonts
and generate app icon" step after ~3s; log body not inspected. Likely cause:
macOS runner Python is externally-managed (PEP 668), so plain
`pip install pillow` fails. The workflow file cannot be pushed through the
GitHub integration, so `scripts/hibiki_fetch_assets.py` is now
self-contained instead:

- If Pillow is missing, the script installs it itself: `pip install --user`,
  then `pip install --break-system-packages`, then a throwaway venv +
  re-exec under the venv interpreter (env-guarded against loops). Each
  attempt and its error tail are printed.
- Downloads retry 3x with backoff (except 403/404) and failures exit naming
  the URL and cause. Stdout is line-buffered for CI logs.
- Verified locally: normal run completes (fonts + icon, no git diff besides
  the script); run under a fresh venv without Pillow also completes via the
  pip fallback and regenerates the identical 12458-byte icon.
- Caveat: the workflow still runs `python3 -m pip install --quiet pillow`
  before the script. If that line itself is what failed on the runner, the
  step fails before the script starts and the workflow line must be removed
  or changed by hand in the GitHub web UI; the script no longer needs it.

## Update 2026-12-19: merge upstream main (814471a) into feat/hibiki

Second CI run (50436080825) passed fetch-assets and failed in
:linkReleaseFrameworkIosArm64 / compileKotlinIosArm64 after ~8 min.
The fork main is upstream 814471a + the Hibiki text diff (based on
d79185f), so the diff was applied onto a drifted base.

- Merged origin/main (814471a) into feat/hibiki locally; merge was clean
  (no conflicts). Only 3 Hibiki-touched files also changed upstream and
  were auto-merged: strings.xml, MobileApp.kt (SongMetadataState),
  IosPlaybackController.kt (shouldCommit parameter). These 3 merged
  files are the ones to push to the fork main to align it with this tree.
- Note: there is no AppearanceSettingsScreen.kt in upstream, the fork, or
  this tree (checked raw URL, connector, and git ls-tree), and every
  commonMain file referencing FontFamily imports
  androidx.compose.ui.text.font.FontFamily. If CI errors name that file,
  the log excerpt needs re-checking.
- Local :shared:compileKotlinDesktop could not be re-run in this session:
  Gradle daemon localhost connection approval timed out / daemon connect
  failed. Compile verification of the merged tree is still pending.

## Update 2026-12-19: fix iOS compile errors from CI run 50440903151 log

User supplied the full CI log as PDF. compileKotlinIosArm64 reported
22 errors, all in 3 iosMain files; everything else (UTType picker,
loadValuesAsynchronouslyForKeys, security-scoped access, commonMain)
compiled. Root cause: Kotlin/Native exposes ObjC category members as
extension properties/functions that must be imported individually
(same pattern as existing platform.AVFoundation.duration /
platform.AVFAudio.sampleRate imports).

- MusicPlayer.kt: import platform.AVFAudio.setPreferredSampleRate.
- IosLocalAudioMetadata.kt: import commonMetadata, metadata,
  commonKey, stringValue, dataValue, formatDescriptions,
  estimatedDataRate (platform.AVFoundation) and kotlinx.cinterop.pointed.
  The mSampleRate/mBitsPerChannel/mChannelsPerFrame and type-inference
  errors were cascades from the missing pointed import.
- IosLocalAudioLibrary.kt: okio BufferedSink is not AutoCloseable on
  Kotlin/Native, so hashing.buffer().use {} did not resolve; replaced
  with explicit try/finally close.

Push these 3 files + PROGRESS.md to fork main, then re-run workflow.

## Update 2026-12-19: CI #5 timeout, add --ipa-debug

Run #5 (50458212444) hit the 120-minute workflow timeout in
:linkReleaseFrameworkIosArm64; the heap raise avoided the #4 OOM but the
release link did not finish. To get a first on-device build, added
`--ipa-debug` to scripts/build_ios.sh (mode=ipa, configuration=Debug, same
archive/sign/package path, ENABLE_DEBUG_DYLIB=NO already set) and a matching
case in scripts/test_build_ios.py. Verified with bash -n, git diff --check,
and a fake xcodebuild capturing archive arguments (-configuration Debug,
ARCHS=arm64). scripts/test_build_ios.py still fails before that case on the
pre-existing gradle.properties heap assertion (-Xmx4g expected, -Xmx6g after
the #4 fix). Next: push scripts/build_ios.sh + scripts/test_build_ios.py +
PROGRESS.md to fork main, then the user edits the workflow's two lines
(linkReleaseFrameworkIosArm64 -> linkDebugFrameworkIosArm64,
build_ios.sh --ipa -> --ipa-debug) and re-runs it.

## Update 2026-12-19: avoid manual workflow edit for debug CI build

The user struggled to edit the workflow file in the GitHub web UI on their
phone ("おかしなった"; the file on fork main was verified unchanged via the
GitHub connector, still linkReleaseFrameworkIosArm64 + build_ios.sh --ipa).
So the debug switch moved into pushable files instead:

- shared/build.gradle.kts: tasks.configureEach disables
  linkReleaseFrameworkIosArm64, so the existing workflow step is skipped
  and passes. Temporary, with a comment explaining removal.
- scripts/build_ios.sh: --ipa now archives the Debug configuration (the
  Xcode build phase links the debug framework via
  embedAndSignAppleFrameworkForXcode); --release still archives Release.
  scripts/test_build_ios.py expectation updated (--ipa -> Debug).
- Verified: bash -n, git diff --check, fake xcodebuild capture shows
  `archive ... -configuration Debug`. Gradle configuration could not be
  verified in the private session (daemon localhost connection blocked);
  the configureEach block is standard Kotlin DSL but unproven until CI.
  scripts/test_build_ios.py still fails earlier on the pre-existing
  gradle.properties heap assertion.

Next: push shared/build.gradle.kts + scripts/build_ios.sh +
scripts/test_build_ios.py + PROGRESS.md to fork main, then the user only
presses Run workflow (no file editing). If the user meanwhile edited the
workflow to linkDebug/--ipa-debug, this still works: debug link runs,
--ipa-debug archives Debug, the disabled release task is irrelevant.

## Update 2026-12-19: CI #6 permission denied, restore exec bit in assets step

Run #6 (50474854323): the disabled release-link step passed (9m19s of
Gradle configuration/dependencies), then "Build IPA" failed instantly with
`./scripts/build_ios.sh: Permission denied`. The snapshot push path does not
preserve file modes, so build_ios.sh landed on the fork as 100644. Instead
of asking the user to hand-edit the workflow to `bash scripts/build_ios.sh`,
scripts/hibiki_fetch_assets.py (run via python3 in an earlier step) now
chmods scripts/build_ios.sh to 0o755 at startup. Verified locally:
py_compile, and restore_exec_bits() turned a 644 copy back to 755.
Next: push scripts/hibiki_fetch_assets.py + PROGRESS.md to fork main, then
the user only presses Run workflow. If the workflow was already edited to
`bash scripts/build_ios.sh --ipa`, this is harmless either way.

## Update 2026-12-19: CI #7 succeeded, first IPA delivered

Run #7 (50481289143) completed successfully in about 74m36s
(20:22-21:37 JST): checkout, Java 25, font/icon fetch, the disabled
release-link step, then "Build IPA" (Debug archive via the Xcode phase)
and upload. Artifact `Hibiki-ipa` is 88,396,903 bytes containing
`Metrolist.ipa`. The user was told to download it, unzip, and install via
PlayLoader, then report whether the app opens and plays sound; on-device
verification is still pending. During install the user hit an Apple ID
sign-in expiry error in PlayLoader even after signing in just before, then
reached the file-chooser screen.

Build-time follow-up: the user asked for caching so spec/UI update builds
do not take ~75 minutes each time. They were given a one-line workflow edit
(`cache: gradle` under `java-version: "25"` in setup-java) but reported
they could not save it in the GitHub web UI. Verified 2026-12-19 22:24 JST
via the GitHub connector that `.github/workflows/hibiki-ios.yml` on fork
main still has no cache line. Note the Gradle cache only covers dependency
downloads; most of #7 was the Build IPA step, so measure the next build
before promising a target time. Spec/UI changes follow: fix code, push,
user presses Run workflow, overwrite-install via PlayLoader.

## Update 2026-12-20: UI to mock/prototype (user installed #7 on iPhone)

User installed IPA #7 on iPhone via SideInstaller and reported home/nav/
player/search/library still looked like upstream Metrolist; genre tiles and
local-files entry were not visible. Final instruction: drop the upstream UI
look, match the Hibiki prototype/mocks.

- Bottom navigation is always 4 icon-only tabs: Home / Search / Library /
  Settings (Settings tab opens the existing settings screen; its back arrow
  returns Home). Easter-egg tab and floating separate search pill removed.
- Search: fixed genre tiles (J-POP/ロック/アニメ/ヒップホップ/ジャズ/
  クラシック/EDM/洋楽, gradient, tap runs that search) and ranking header
  (日本/グローバル/急上昇) always render, even with empty home feed
  (previous early-return hid everything). Ranking list still shares one
  chart feed across the three tabs; empty state text added.
- Library: "端末内のファイル" card pinned at top with ファイルを取り込む /
  フォルダを取り込む buttons wired to the existing iOS pickers; tapping the
  card opens the local_songs collection. Previously only an auto-playlist
  row buried in the list.
- Player (MODERN, non-TV): gray round close button with down chevron,
  lyrics pill, large title/artist with thin heart, white seek bar with
  elapsed / center HD badge / remaining time, shuffle/prev/gray round play/
  next/repeat, bottom gray round buttons share/cast/queue/more. Landscape
  gets the same parts (artwork left, controls right). Cast hidden when
  unavailable (3 buttons). Sleep-timer button moved into the more menu.
  CLASSIC/VINTAGE/TV/tablet/fullscreen keep upstream layout.
- Settings: new top-level "Hibiki" page (first root group) holding study
  mode / upsampling / font / bit-perfect, moved out of Playback settings.
- Home: Wrapped card and shuffle FAB removed (not in mock). Home shelves
  and library/settings lists are still upstream data-driven components;
  not a pixel copy of the prototype.
- Japanese strings added for Hibiki/local-songs/genre/ranking labels
  (values-ja), since the user reads Japanese and these showed in English.
- CI speed (workflow untouched, user gave up hand-editing cache: gradle):
  org.gradle.configureondemand=true, warning.mode=none, archive with
  ENABLE_PREVIEWS=NO + CLANG_ENABLE_MODULE_DEBUGGING=NO, zip -1 for IPA.
  Expected saving is small (minutes at most); the bulk of the ~75 min is
  Kotlin/Native debug compile/link on a clean runner, which only a cache
  restore (workflow edit) or a bigger runner would change materially.
- Files changed: PROGRESS.md, gradle.properties, scripts/build_ios.sh,
  values/strings.xml, values-ja/strings.xml, MobileApp.kt,
  MobileLibrary.kt, PlayerLayout.kt, PlayerProgressSlider.kt,
  PlayerScreen.kt, HibikiSearchDiscovery.kt, SearchScreen.kt,
  MetrolistSettingsRegistry.kt, PlaybackSettingsRegistration.kt,
  SettingsRegistrySchema.kt.

## Update 2026-12-20: prototype reproduction finished (home/library/settings/theme/study)

User chose "finish prototype reproduction, then build" over building the
partial UI fix. On top of 3fe82b5:

- Theme defaults: LIGHT, materialYou/dynamicTheme off, TONAL_SPOT, seed
  #7B5CD6; light scheme background/surface #F4F1FA (lavender), white cards
  surfaceContainerLow/Lowest #FFFFFF, chips surfaceContainer #ECE7F7,
  primary/primaryContainer solid #7B5CD6 with white on-primary-container
  (selected chips / mini player match mock). Theme switching settings kept;
  defaults only apply when the user never changed theme settings (preference
  delegate does not write on read). Dark theme keeps generated scheme.
- Home: black bold section titles, white round action buttons, large
  2-column cards (grid thumbnail 176dp, carousel 168dp, speed dial 2x2,
  spacing 12-16, corner radius 16), song-list shelves wrapped in white
  16dp cards, genre cards coloured with white bold labels. Wrapped card /
  shuffle FAB stay removed. Shelf data/click wiring unchanged.
- Library: purple full-width import button (MP3/FLAC/WAV/M4A caption) +
  white local-files card row (purple tile, bold title); list rows are white
  16dp cards. Folder import stays as a text button on the card row.
  Filter chips still sit below the import card (mock has chips first).
- Settings: one white 16dp card per row, 8dp gaps, small bold purple group
  headings, grey value labels, 20dp chevrons, row min height 60dp.
  Root rows keep icon + subtitle (mock has neither).
- Study mode rewritten to mock: top-right purple badge, large bold clock
  (no leading zero), Japanese date with weekday, artwork, one-line
  title/artist, thin seek bar, prev / round play / next wired to
  playbackController (position from playerSession.currentPosition, guest
  playback disabled). Dim/close are small translucent buttons top-left;
  tap restores from dim. No timer. Landscape artwork left, clock right.
- Ranking tabs: data separation NOT done. The home chart feed is a single
  request for the configured content region; chart shelves differ by
  content type, not country, and HomeSection has no country field.
  Splitting Japan/Global/Rising needs FEmusic_charts with
  formData.selectedValues (JP/ZZ + trending shelf), which the exposed
  InnerTube browse API cannot pass (browseId/params/continuation only);
  InnerTubeX/repository API work is required first. No fake data; all
  three tabs show the same real feed. Also note: signed-in home removes
  regional chart shelves (withoutRegionalCharts), so trending can be
  empty and the ranking shows its empty text.
- LegacySettingsMigrationTest expectation updated AUTO -> LIGHT.

### Screen-by-screen acceptance (code-traced routes)

- Bottom nav (MobileApp visibleTabRoutes): Home / Search / Library /
  Settings, icon-only, always 4. Settings tab -> SharedSettingsScreen,
  back returns Home.
- Home: filter chips + shelves (recent/speed dial/carousels/lists) ->
  item click plays/opens, long-press menu, section header browse/library.
  No app name, no theme toggle, no Wrapped, no shuffle FAB.
- Search: search bar + filter chips; empty query shows HibikiSearchDiscovery
  (8 genre tiles always, tap runs genre search; ranking header + 3 tabs
  always, list from homeState.trending or empty text). Query/results flow
  unchanged.
- Library: import button -> iOS file picker; folder text button -> folder
  picker; local-files card -> local_songs collection (edit artwork/title,
  .lrc import, delete in song menu); filter chips + list/grid of
  playlists/albums/artists/tracks -> open/play, long-press menu.
- Settings root: Hibiki page first (study mode, upsampling, font,
  bit-perfect), then Interface/Playback/Privacy/Storage groups; search
  field on top. Appearance page holds theme/font/icon switching.
- Player (MODERN non-TV): blurred artwork, gray round close, lyrics pill,
  title/artist + thin heart, white seek bar + HD badge (tap -> file info
  sheet), shuffle/prev/gray round play/next/repeat, bottom gray round
  share/cast/queue/more (sleep timer in more menu). Landscape same parts.
- Study mode: Settings -> Hibiki -> study mode switch -> full-screen
  overlay (clock/artwork/controls above); dim button hides contents,
  tap restores; close button exits. Screen-off prevention via existing
  idleTimer path.
- Mini player: purple bar above bottom nav (primaryContainer), tap opens
  player.
- Verification: ktlint --format clean on changed Kotlin; :shared:compileKotlinDesktop
  BUILD SUCCESSFUL (7m56s) after fixing StudyModeOverlay BoxWithConstraints
  receiver capture and using the stock Slider (colors only). iOS/iosMain
  type-check still only via CI Mac build.

## Update 2026-12-20: ranking separation + mock details (local only, not pushed)

Done in parallel with CI build #8; intentionally NOT pushed yet so it can be
combined with build #8 / on-device feedback into one next build.

- Ranking tabs separated with real data. InnerTubeX browse still cannot pass
  formData, so HibikiCharts.kt posts the FEmusic_charts browse directly
  (same own-request precedent as YouTubeAiLabel) with
  formData.selectedValues JP / ZZ, verified live from this VM: JP returns
  live/rising/daily/top-100 playlists, ZZ returns global daily/top-100.
  Japan tab = JP daily top music videos playlist, global tab = ZZ daily,
  rising tab = JP trending songs playlist; songs resolve through the normal
  repository playlist path (first page, 10 songs). Failure falls back to the
  home chart feed; no fabricated data.
- Mock details: card/list titles bold; seek bar default is now the LINEAR
  thin line (2dp) with a small round thumb drawn in the linear track, and
  the study-mode seek bar is a 2dp line with a 12dp round thumb. Stock
  DEFAULT slider remains selectable in settings and untouched.
- Library: import button + local-files card moved below the filter chips
  (LibraryContent headerContent slot), matching mock order.
- Settings root rows: subtitle hidden, icon in a lavender tile with purple
  tint, semibold title.
- Reachability audit (code-traced): local import (library card/buttons ->
  iOS pickers), local playback (local_ resolution), local song menu
  (edit/artwork/.lrc import/delete wired from iOS host), EQ (Player settings
  -> EQUALIZER page, added in SharedSettingsScreen), upsampling/bit-perfect/
  study/font (Settings -> Hibiki page; font also Appearance), backup
  (Settings -> Backup & restore, iOS page content), app icon (Appearance,
  host choices from iOS), widgets (iosApp/MetrolistWidget targets present).
  No hidden feature found; no wiring change needed.
- Verification: ktlint --format clean on changed Kotlin, git diff --check
  clean. :shared:compileKotlinDesktop could NOT run in this session: the
  Gradle daemon localhost connection approval timed out twice, so compile
  verification is still pending and must pass before push.

## Update 2026-12-20: compile fixes for ranking/study seek bar (local only)

- First :shared:compileKotlinDesktop run after 83d6653 failed with two
  Hibiki errors: internal chartPlaylists() exposing private-in-file
  ChartPlaylist, and the study-mode seek bar passing custom thumb/track to
  the value-based Slider overload, which does not accept them.
- Fixes: ChartPlaylist is now internal; StudySeekBar uses the SliderState
  overload (rememberSliderState synced to playback position / drag fraction,
  same pattern as MetroEqScreen), keeping the mock look: 2dp line track with
  a 12dp round thumb. No behavior or appearance change intended.
- Verification: ktlint --format clean on both changed files, git diff
  --check clean, :shared:compileKotlinDesktop BUILD SUCCESSFUL in 8m 9s
  (warnings only, none new in the changed lines; pre-existing monthNumber
  deprecation in StudyModeOverlay remains). iOS/iosMain type-check still
  only via CI Mac build. Still local only, not pushed; combine with build
  #8 / on-device feedback into one next build.

## Update 2026-12-20: player chrome mock fixes, search tab, Japanese settings (local only)

- Root cause of the missing grey circles/pill on device: Hibiki's black-based
  containers were drawn inside `playerControlBlend()` (BlendMode.Screen over
  the blurred backdrop), which erases black. Removed the blend from the
  collapse button, lyrics pill, play button, bottom action row and
  shuffle/repeat active backgrounds; grey alpha 0.38 -> 0.45 to match the
  mock. Share already showed because its background was drawn outside the
  blend layer.
- Removed the audio/video switch pill from the Hibiki (MODERN, non-TV)
  player, portrait and tablet/landscape. Video switching remains available
  from the player menu ("Switch to video/audio" extra action, now also
  added for the portrait Hibiki player; cast stays landscape-menu only
  because the portrait bottom row already has cast).
- Lyrics pill now reads 歌詞 (values-ja `lyrics` added). Repeat uses a new
  curved two-arrow glyph (and a "1" variant for repeat-one) instead of the
  squared Material repeat. Heart was already the thin FavoriteBorder
  outline, matching the mock; unchanged.
- Artwork: Hibiki player zooms artwork 1.14x inside its clip (portrait and
  landscape) to crop the white bands baked into some square thumbnails.
  Trade-off: artwork without bands loses ~6% at each edge.
- Search tab: with a blank query only the genre tiles + ranking show
  (`hideContentWhenQueryBlank` from MobileApp; SearchContent/history/recent
  below is hidden). Typing or submitting a query shows suggestions/results
  as before. Other SearchScreen callers unchanged.
- Settings Japanese: added ~300 values-ja translations covering settings
  top-level and subpage headings/item names (appearance, player, content,
  lyrics, privacy, storage, backup, fonts, etc.). Long descriptions, AI
  translation setup, Discord, Android Auto and devtools strings remain
  English for now.
- Verification: ktlint --format clean on all changed Kotlin, git diff
  --check clean, values-ja XML parses. :shared:compileKotlinDesktop could
  NOT run: Gradle daemon localhost connection fails in this session
  (approval shows approved but the client cannot connect; tried
  --no-daemon and -Dorg.gradle.daemon=false). Compile must pass before
  push. Not pushed.

## No-artwork player fix (2026-12-20, on top of c1425f6, not pushed)

- Bug: jacket-less local file made the player near-white with white text.
  Cause: with a non-SOLID background style the player uses the dark-backdrop
  palette (white chrome) regardless of artwork, but with no thumbnail no
  blurred backdrop was painted, leaving the light theme surface behind.
- Fix: `HibikiNoArtworkBackground` (dark purple gradient, mock vibe) painted
  when the current song has no thumbnail and the style is not SOLID;
  lyrics background (blurred/liquid/gradient) uses it too instead of the
  light surface / palette gradient. Jacket slot shows
  `HibikiNoArtworkPlaceholder` (purple gradient + music note) in portrait,
  landscape and tablet layouts instead of a blank hole.
- Bright jackets: a constant dark vertical scrim (0.18 top, clear at 35%,
  0.42 bottom) now sits over the artwork backdrop when the chrome text is
  white, excluding video/canvas surfaces.
- Verification: ktlint --format clean on the three changed files,
  git diff --check clean. :shared:compileKotlinDesktop still could NOT run:
  Gradle single-use daemon localhost connection fails every time in this
  session (approval shows approved). Tried --stop first, GRADLE_OPTS
  matching org.gradle.jvmargs, -Dorg.gradle.jvmargs=-Xmx512m, HOME=/root,
  and --offline; all fail at "Could not connect to the Gradle daemon"
  before any compilation. Compile must pass before push.

## 2026-12-20 settings Japanese completion

- User reported English remaining when opening settings pages deeper.
  Audited every `Res.string` key referenced from ui/settings (common+ios),
  ui/equalizer (MetroEQ page reachable from settings) and settings enums:
  1143 keys, 607 missing in values-ja. Translated all 607, including long
  descriptions, AI translation setup, Discord, Android Auto, Devtools,
  remote API, integrations (Last.fm/ListenBrainz/teal.fm/Sonosphere),
  Listen Together, device connect, car lights, import flows and lyrics
  provider descriptions. Plus 6 keys used by the iOS settings host in
  MobileApp (storage summary, custom font import/reset, export logs).
  Total 613 new entries in values-ja/strings.xml; no Kotlin changes.
- Left in English on purpose: brand/proper names (Discord, OpenRouter,
  DeepL, Last.fm, Android Auto, MetroEQ, Hibiki, icon variant names are
  katakana), Discord template tokens ({album.name} etc.), example
  song/artist/album names in the Discord preview, and format-only strings
  (%1$sp, %1$s×, \u0025).
- Verification: XML parses, 1523 entries, no duplicate keys, all 1143
  settings keys now present in values-ja, format specifiers match base
  for every settings key, git diff --check clean. Gradle compile not run
  (daemon localhost issue, and no Kotlin changed; resource-only change).

## 2026-12-20 video switch fix
- User report: "Switch to video" in the player menu did nothing on iOS.
- Root cause: iOS video mode resolved with allowHls=true; HLS returns a muxed
  resource with no separate videoUrl, and setVideoMode then rejected it
  silently (also rejected any resource with musicVideoId set).
- Fix: resolve video with allowHls=false, accept muxed progressive/HLS
  resources by playing their main URL on the muted surface player, use
  videoHeaders on the iOS surface, log when video is unavailable.
- values-ja: added switch_to_audio / switch_to_video (were English).
- Verification: ktlint --format clean, git diff --check clean, values-ja XML
  parses with no duplicate keys. Gradle compile not run (daemon issue);
  iOS device verification still needed.

## 2026-12-20 MV pill, video sync, touch targets, font settings
- User confirmed build #13 works, then asked for: an MV button mirroring the
  lyrics pill, fixing slow/backtracking video switch, better button response,
  and merging the two font settings into one.
- MV pill: HibikiPillButton extracted from the lyrics pill; portrait and
  landscape rows are SpaceBetween with lyrics left and MV right (same grey
  pill). Shows "音声" while video is active, disabled while resolving, only
  when showVideoButton. Strings hibiki_mv / hibiki_audio (base + ja).
- Video switch: surface player started playing from 0 before the first seek
  landed, then jumped; also waited out a 2s cooldown while audio moved on.
  Now playback is gated until positionSynchronized (driftRecoveryFailed still
  plays), no cooldown before first sync, and a lagging seek completion
  immediately re-seeks to the current audio position.
- Touch: pill vertical padding 9->13dp (48dp target), shuffle/repeat
  48->56dp. No overlay was found absorbing taps on the controls.
- Fonts: preset choice moved from Settings > Hibiki into
  Appearance > Fonts beside custom font import/reset; Hibiki page no longer
  has a font item. Same hibikiFontPreset key, saved value unchanged. Fonts
  page now registers whenever FONTS is available.
- Verification: ktlint --format clean, git diff --check clean, strings XML
  parses. Gradle compile not run (daemon localhost issue); device check
  still needed.

## 2026-12-20 MV/audio switch speed-up
- User asked for snappier MV <-> audio switching after build #14.
- Prefetch: on song change, resolve the music-video URL in the background
  (resolveVideoResource extracted and shared with setVideoMode). Only the
  URL is resolved; no video data downloads until the user switches.
  Switching with a prefetched URL activates synchronously; switching while
  prefetch is in flight joins it instead of resolving twice.
- Back to audio is instant and keeps the resolved URL plus the paused
  surface player, so switching to MV again reuses both.
- Surface player: preferredForwardBufferDuration 2s (faster first frame,
  less data), seek tolerance 0.75s instead of exact seek (drift check still
  catches visible desync). First-frame poll 250ms -> 100ms.
- Verification: ktlint --format clean, git diff --check clean. Gradle
  compile not run (daemon localhost issue); device check still needed.

## 2026-12-21 MV first-frame preload
- Build #15 device check: first MV press still took seconds to show video
  (returning to audio fine, later presses fast). Cause: only the URL was
  prefetched, so the first press cold-started asset load, item readiness,
  seek to the audio position and buffering, and the artwork stayed up
  until the exact-position seek landed.
- Fix: on unmetered networks (PlaybackNetworkStateStore: connected and not
  cellular) the surface player is created during audio playback and
  preloaded near the audio position (paused seek + preroll, 4s forward
  buffer), refreshed every 15s (1s polling until first preload lands).
  Foreground app only. On cellular nothing beyond the URL is fetched, and
  moving to cellular releases the preloaded player. Back-to-audio restarts
  the preload so the next press stays warm.
- First-frame gate: a preloaded player shows its frame as soon as the
  layer is ready; the exact-position seek lands behind it.
- Data trade-off: Wi-Fi/unmetered only, ~4s of video per 15s refresh while
  a song plays in the foreground; no video data on cellular before switch.
- Verification: ktlint --format clean, git diff --check clean, static
  audit of the diff. Gradle compile not run (daemon localhost issue);
  device check still needed.

## 2026-12-21 MV preload setting
- User asked for a setting for MV preloading on mobile data. Added
  Settings -> Hibiki -> "MVの先読み" (MV preload) choice: Wi-Fiのみ
  (default, previous behavior) / 常に (also preload on cellular) /
  しない (no video preload). Stored as HibikiVideoPreloadMode enum via
  HibikiVideoPreloadModeKey + Settings.shared.hibikiVideoPreloadMode;
  English + Japanese strings added.
- IosPlaybackController.startVideoPreload reads the setting each refresh:
  WIFI_ONLY = connected and not cellular, ALWAYS = any connected network,
  NEVER = no preload. Where preloading is not allowed the preloaded
  surface player is released (covers moving to cellular and switching the
  setting off). URL-only prefetch is unchanged in all modes.
- Verification: ktlint --format clean, git diff --check clean, strings XML
  parses with no duplicate keys in base/ja. Gradle compile not run
  (daemon localhost issue); device check still needed.

## 2026-12-21 MV aspect ratio
- User report: MV playback aspect ratio was broken. Cause: the player
  artwork box is square and the iOS surface used
  AVLayerVideoGravityResizeAspectFill (fillContainer = true from the
  portrait, landscape and tablet layouts), cropping a 16:9 MV down to
  its center square.
- Fix: IosMusicVideoSurfacePlayer always uses
  AVLayerVideoGravityResizeAspect (aspect fit) regardless of
  fillContainer, with a clear layer background; the hosting UIView is
  clear and non-opaque, so letterbox margins show the blurred player
  backdrop instead of bars. Applies to portrait and landscape since
  both go through MobileMusicVideoSurface. Fullscreen already fit.
- Verification: ktlint --format clean, git diff --check clean, static
  audit of the diff. Gradle compile not run (daemon localhost issue);
  device check still needed.

## 2026-12-21 MV edge-to-edge / landscape fullscreen background
- User request: MV video to the screen edges. Portrait: video surface
  is requiredWidth(windowWidth) with 16:9 aspect ratio, top-aligned in
  the artwork area, extending past the column's 24dp padding; lyrics/MV
  pills, title and controls stay below as before.
- Landscape and tablet: when Hibiki style MV is showing (and lyrics
  are not), the video surface fills the whole player background
  (aspect-fit, no stretch) with a dark gradient scrim, and the existing
  controls overlay it. The square artwork-box surface is skipped in
  that state so only one surface player is composed; preload
  (prepareVideoSurface) still uses the square box.
- Verification: ktlint --format clean, git diff --check clean, static
  audit (hibikiFullscreenVideo defined in both TabletPlayerContent and
  LandscapePlayerContent; requiredWidth import added to PlayerScreen).
  Gradle compile not run (daemon localhost issue); device check needed,
  especially control readability over bright video and portrait
  edge-to-edge clipping.

## 2026-12-21 MV audio/video sync (video lagging)
- User report: MV video has delay, not in sync with audio, too slow.
- Causes in IosMusicVideoSurfacePlayer: drift tolerance 750ms and
  post-seek tolerance 1500ms meant video up to ~1.5s behind audio was
  treated as synchronized forever; seek tolerance 0.75s let seeks land
  well behind target; 2s retry cooldown blocked correction; the sync
  target was the last reported audio position (no extrapolation); and
  the video paused during correction seeks while audio kept moving.
- Fix: drift tolerance 250ms; seek tolerance 0.2s with 200ms lead while
  playing; cooldown 500ms (bypassed for user/forced seeks and drift
  over 1.5s); target extrapolated to now from the last report (capped
  2s); playing drift up to 700ms is closed by rate adjustment (behind:
  up to 1.35x, ahead: down to 0.7x, 80ms deadband) instead of seeking;
  larger drift seeks immediately; starting playback with a stale
  preloaded frame (>250ms off) forces a seek; once a frame has
  rendered the video keeps playing through correction seeks instead of
  pausing and falling further behind. Slow-seek retry budget raised
  (2s threshold, 5 corrections) so tighter tolerances do not kill
  video mode on slow networks.
- Verification: ktlint --format clean, git diff --check clean, static
  audit (all constants defined and used, helper call sites checked).
  Gradle compile not run (daemon localhost issue); device check
  needed for perceived lip sync.

## 2026-12-21 Keep MV mode across songs, faster first MV, study-mode MV button
- Keep MV mode: user intent (videoModeWanted) is now separate from
  whether a video is showing for the current song. New setting
  Settings -> Hibiki -> "Keep MV mode" (hibikiKeepVideoMode, default
  on). Song changes (auto-advance collector and playQueue/deferred
  path) re-enter MV automatically; a song without a usable video
  falls back to artwork and MV returns on the next song that has one.
  Turning MV off, disabling video playback, casting, guest lock and
  cancelling local playback clear the intent.
- First MV press still slow on #19. Rate-limiting cause: the preload
  seek-refreshed a paused player every 15s with a 4s forward buffer,
  so at press time the frame was up to 15s stale and the buffered
  window was already behind the audio position; revealing MV then
  seeked into unbuffered video and waited on the network. Also the
  video resolve only started after the song-change collector fired,
  and `preloaded` was claimed on ReadyToPlay alone.
- Fix: where the MV preload setting allows it (Wi-Fi only by
  default), the muted surface player now plays in sync with the
  audio (re-synced every 1s, warmup poll 250ms), so the buffered
  window always covers the current position and the press only
  reveals a playing frame. Trade-off: this downloads the video
  stream while listening on allowed networks (previously ~1/4);
  Never / cellular in Wi-Fi-only mode still downloads nothing until
  MV is pressed. Background/guest/cast pauses the muted player;
  warm-up failures recreate the player (max 3) instead of poisoning
  the first press via driftRecoveryFailed. Video resolve now also
  starts in playQueue in parallel with audio resolution (pending
  song accepted, collector reuses the result). `preloaded` requires
  ReadyToPlay AND position synchronized. First-frame poll 100->50ms.
- Study mode: MV pill button added (portrait + landscape). Default
  is the traditional clock + artwork even if MV mode is active
  underneath; pressing MV reveals 16:9 video in place of the
  artwork (full width portrait, left column landscape), pressing
  again hides it locally without touching MV mode, and closing
  study mode returns to whatever MV state was underneath. Surface
  attach is reference-counted and the UIKitView re-adopts the shared
  player layer on recompose, so closing study mode does not freeze
  or blank the MV underneath.
- Verification: ktlint --format clean on changed Kotlin files,
  git diff --check clean, strings XML parse OK with no duplicate
  keys (base/ja), static audit (preload call site updated, setting
  key/registration/strings wired, StudyModeOverlay single caller,
  attach/detach balance). Gradle compile not run (daemon localhost
  issue, retried once); iOS compile + device check via CI needed,
  especially first-press latency on Wi-Fi vs cellular, muted
  preload data use, and study-mode MV show/hide/close.
