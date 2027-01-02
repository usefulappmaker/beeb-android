# Beeb Preview playback statistics

All 25 JVM tests passed. Debug, instrumentation and unsigned release APKs built successfully. Debug and release lint each reported 46 existing warnings and zero errors. APK inspection confirmed that the panel implementation, sampler and statistics controls are absent from the release build.

On a 1080p Android TV API 31 emulator, all six offline playback tests passed, including MENU cancellation, repeated keys, one-second updates, focus retention and toggling statistics from Received stream. The caption appearance test and the BBC live and on-demand tests passed. Both BBC tests checked that the panel reported HLS.

For physical acceptance, repeat these steps on a live channel and an on-demand programme in Beeb Preview.

1. Start playback. The panel should be off. Press MENU briefly to open Received stream, or select the quality badge with Up, Right and OK from Play/Pause.
2. Choose Show statistics. The dialogue should close and the panel should update without taking focus. Let the playback controls fade. The panel should remain visible.
3. Reveal the controls, select subtitles and navigate the timeline. Check that the panel clears the programme header and leaves controls and captions readable.
4. Hold MENU, then release it. Expect one toggle and no dialogue. If Fire OS intercepts MENU, use Show statistics or Hide statistics in Received stream.
5. Leave playback with statistics enabled. Start another programme and check that statistics are off. On UHD content, compare the received signal with the TV's own output information separately.

Physical Fire TV behaviour, UHD delivery and TV output mode still require device checks.

# Playback remote navigation

The debug, instrumentation and unsigned release APKs built successfully. All 21 JVM tests passed. Debug and release lint each reported 46 warnings and zero errors, down from 47 warnings.

On a 1080p Android TV API 31 emulator, all four offline navigation tests passed. The caption appearance check and the BBC on-demand and live caption integration tests also passed. Both BBC playback tests reached the quality badge with D-pad input. Physical Fire TV acceptance and physical HDR output remain unverified.

Run the offline regression suite on an authorised Android TV emulator with the debug and instrumentation APKs installed. Replace `EMULATOR_SERIAL` with its ADB serial.

```sh
adb -s EMULATOR_SERIAL shell am instrument -w \
  -e class org.beebplayer.android.PlaybackNavigationDeviceTest \
  org.beebplayer.android.debug.test/androidx.test.runner.AndroidJUnitRunner
```

The test APK includes a silent black H.264 clip so the tests can use the real Media3 controller without network access. To recreate the fixture with FFmpeg, run the following from the repository root.

```sh
mkdir -p app/src/androidTest/assets/fixtures
ffmpeg -f lavfi -i color=c=black:s=320x180:r=5:d=60 -an -c:v libx264 \
  -profile:v baseline -g 10 -pix_fmt yuv420p -movflags +faststart app/src/androidTest/assets/fixtures/black-screen-60s.mp4
```

On a physical TV, repeat the following on a live channel and an on-demand programme with a visible quality badge.

1. Reveal controls with OK. From Play/Pause press Up, pause for two seconds, then press Right. The focus outline should move from programme details to the badge without seeking or hiding.
2. Select the badge. Received stream should stay open until dismissed. Back should restore badge focus. Left should return to details, OK should open the programme information and Down from either header item should return to Play/Pause.
3. Try MENU while controls are hidden. If the TV passes the key to the app, the same dialogue should open. While playing, successive Back presses should close the dialogue, hide the controls and leave playback.
4. Verify the ordinary 1.5-second fade, five seconds after directional navigation and persistent paused controls. Check timeline scrubbing, hidden Left/Right seek, subtitles, Settings and any available Skip or Play next action.

# Android TV 0.1.6 validation

- Signed release APK and debug APK assembled successfully; release and debug Android lint passed.
- 19 JVM tests passed, including live playlist clocks/discontinuities, MPEG-TS PTS wrap, fragmented TTML conversion, native-rendition generation, search ranking/cancellation and the existing identity/playback tests.
- Three final Android emulator checks passed: responsive typing while catalogue refresh is active; clipped/scrollable long descriptions with a separate Play area and requested Settings removals; live updates to Android caption font scale and foreground colour; and real BBC live TTML fragments decoded into timed cues by Media3’s native WebVTT parser.
- Screenshots were inspected. The long-description screenshot intentionally uses an oversized synthetic synopsis with no artwork to stress scrolling; it is a regression fixture, not a real film playback capture.
- Live BBC playback exposed a selectable English track. A preliminary run delivered native caption cues. Subsequent full-video checks failed with decoder initialisation/timeouts in this emulator, so end-to-end live A/V/caption synchronisation is not marked passed. The final service/parser check verifies actual downloaded BBC text and timestamp mappings without claiming television output.
- Live now uses the default live-edge position rather than an explicit VOD resume position of zero.
- No physical Shield was available. The capability report explains Android’s reported HLG and HEVC Main 10 support; it does not prove the cause on an individual Shield/display/receiver chain. Physical 4K/HDR output for this build remains unverified.
- Signing key/application ID and saved-identity format are unchanged. No real identity was replaced, exported or deleted while testing this update.
- The signed release APK was installed in place over 0.1.5 on a physical Chromecast with Google TV and launched successfully. Version 0.1.6 / code 7 was verified and the original first-install timestamp was retained. This verifies update/launch, not every playback fix on the device.

## Historical validation

# Android 0.1.5 validation

## Playback lookup and on-device UHD setup

Thirteen JVM tests pass, including current episode matching, replacement/UHD version priority, expired/future/accessibility-version filtering, malformed service responses, certificate/key matching, certificate expiry, strict configuration parsing, cancellation and HLG signalling.

On the physical Chromecast with Google TV, the downloaded TwinVine configuration passed certificate/key validation and authenticated to BBC. The bounded probe retrieved a static HEVC 2160p DASH representation and verified BT.2020/HLG signalling in its initialization data. The test did not save the real candidate identity. This verifies service access and stream signalling, not actual video decoding or the television's HDR output mode.

A live HD resolver test also passed on the Chromecast: Vigil resolved through the current episode API to a fresh HLS media playlist. No video playback or output-mode assertion was made by that network test.

A separate physical-device fixture test confirmed that a failed or cancelled probe preserves the original encrypted identity; only a successful verification commits the candidate. All fixture identities were synthetic and removed after testing. The existing release identity was not used or replaced by these tests.

The initial emulator live probe was unsuccessful. The physical Chromecast passed the same flow; no emulator live-stream verification is claimed. Signed release and debug builds and lint pass. Older verification history follows.

# Earlier Android verification

This is an initial Android TV port. The checks below distinguish completed tests from features that still need device testing.

## Hardware feedback

The user confirmed successful 4K HDR HLG playback on their Chromecast with Google TV using the 0.1.0 build. This is user-observed hardware validation; it does not imply Widevine DRM support (this implementation uses unprotected DASH).

## 0.1.3 native player and identity recovery

Playback uses Media3's unmodified default controller with a small quality badge and supplementary programme metadata. The custom Cinema transport is removed. The episode Play button is logo-only with an accessible Play description.

A synthetic identity was imported in the 0.1.2 preview app on the physical Chromecast, then the 0.1.3 APK was installed over it with `adb install -r`. The identity and wrapping key remained usable. The same device test verified automatic migration to a recovery copy, recovery from damaged primary ciphertext, rejection of an incorrect backup password without replacing the working identity, and portable backup restoration after deleting the old device key.

The signed release was then installed in place over the existing release on the Chromecast. Its Settings screen confirmed version 0.1.3 and a connected, readable UHD identity; the original app installation was preserved. This confirms local identity access, not a fresh BBC authorisation/playback test.

Two additional JVM tests cover backup round trips, independently randomised encryption, wrong passwords, tampering, malformed input and short passwords. Two other device tests cover local history and pinned provisioning. Full live playback/rewind UI checks encountered a decoder timeout on this Chromecast; do not interpret the identity tests as verification of every playback state. The user's earlier 4K HLG confirmation applies to the earlier release. File-picker behaviour and Downloads backup UI remain device-dependent.

## Live home cards

On the physical Chromecast, the provider test passed: landscape channel cards publish, a second publish updates them without duplicates, and each stored intent resolves to its corresponding live channel. This verifies the Android TV provider and links; Google TV launcher visibility/placement and full live playback still need user confirmation.

## Completed

- Debug and signed release APK builds; debug/release Android lint, with no errors. Nonfatal lint warnings remain.
- Eight JVM tests (including two portable-backup tests): individual episode artwork, plain banner artwork, BBC IDs, playlist URL/query handling and selection, skip intervals, episode ordering and completion policy.
- Android TV emulator: real BBC homepage/catalogue discovery and native BBC video decoding at 1920×1080, with playback position advancing and subtitle tracks discovered. This was a successful initial run, not a long-duration reliability test.
- Device tests for saved programmes, persistent local progress, completion/next-episode policy and rejecting invalid provisioning links.
- Synthetic HTTPS provisioning: incorrect certificate pin rejected, correct pin imported, encrypted private storage survives a new vault instance, selector client constructed, and Forget removes the identity. No personal TwinVine identity was used.
- Public source packaging excludes local build output, account paths, credentials and signing keys. The release signing certificate uses a generic Beeb identity.

## Still to verify

- Sustained playback, physical remote navigation and suspend/resume on actual Android TV/Google TV hardware.
- Full native subtitle rendering and automatic restoration after a ten-second rewind. The integration test is included, but later emulator runs stalled in the display/audio codec pipeline or failed DNS; that extended test has not passed. The tvOS behaviour was separately confirmed by the user, which does not establish Android behaviour.
- Real TwinVine helper-to-device interoperability and BBC authorisation with an accepted personal UHD identity. The synthetic pinned-transfer/encryption check does not prove UHD access.
- Broader physical 2160p HLG/HEVC device compatibility and automatic HD fallback. The app's received-format label does not independently establish the TV's output mode.
- Live-channel playback, all programme types, and skip markers across the changing BBC catalogue.

The app uses native Media3 HLS/DASH and subtitle rendering; the optional computer helper only transfers an identity. API/CDN availability and device codec support can change. Do not interpret a catalogue 4K badge as a successful HDR playback test.

## Reproduce

From the source folder with the documented SDK/JDK installed:

```sh
./build.sh assembleDebug testDebugUnitTest lintDebug assembleDebugAndroidTest
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w org.beebplayer.android.debug.test/androidx.test.runner.AndroidJUnitRunner
```

The live integration test accesses current BBC services and requires an eligible network. The identity test skips if an existing identity is configured, to avoid replacing it. Debug diagnostics contain numeric playback state rather than signed stream URLs and are disabled in release builds.

## Android TV Browse/Search preview

The emulator discovery check verifies the UHD collection, searches across the complete bundled catalogue (including non-UHD programmes), empty queries, case/accent handling and native keyboard presentation. Real BBC refresh completed with 3,647 records and 95 known UHD titles. Debug build and Android lint pass. The installed system speech-recognition intent resolves; actual microphone transcription has not been tested.
