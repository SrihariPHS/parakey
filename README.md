# Parakey 2.0

**A real Android keyboard with private, on-device voice typing.**

Parakey puts the NVIDIA **Parakeet TDT-CTC 110M** speech model inside a
Gboard-style keyboard. Tap the mic, speak, then tap the square to insert text in whatever
app you are typing in. Audio stays on the phone. No account, no cloud, no
keylogging, no overlays.

## Using the new features

- Open **Layout** to switch between docked, split and floating. Split separates
  the two halves at 520 dp or wider. Drag the floating handle to move the panel.
  Password and number fields return it to the bottom.
- Open **Typing** to add Spanish, French, German or Brazilian Portuguese
  alongside English. Each dictionary protects familiar spellings and suggests
  accented words. Swipe, phrase prediction and speech are English.
- **Adapt to apps** is optional. Chat apps such as WhatsApp get conservative
  corrections and emoji suggestions. Gmail and Outlook format dictated text.
  Keep, Obsidian and Samsung Notes continue bullet lists. Termux, Acode and
  QuickEdit use literal typing with indentation. The IME uses the package name
  supplied by the editor and never requests a list of installed apps.
- On the emoji page tap **Search emoji**. In clipboard history tap **Search**.
  Search terms stay in the keyboard until you select a result or close search.
- Tap an alternative after swiping or a phrase suggestion to fix adjacent
  typos. A multiword edit can be undone immediately. The English predictor
  updates in the background and uses only phrase tables during battery saver.
- Enable **Stop after silence** for hands-free stopping after speech. The
  detector measures sound levels, so noise can keep it listening. Tap stop
  at any time. Optional cleanup handles short repetitions and common English
  verb errors. Review dictated text before sending.

![Parakey keyboard](docs/keyboard.png)

| Voice panel | Password privacy | Clipboard |
| --- | --- | --- |
| ![Voice panel](docs/voice.png) | ![Password field](docs/password.png) | ![Clipboard panel](docs/clipboard.png) |

| Light · Sunset | Dark · Violet | AMOLED · Rose |
| --- | --- | --- |
| ![Light sunset theme](docs/theme-light-sunset.png) | ![Dark violet theme](docs/theme-dark-violet.png) | ![AMOLED rose theme](docs/theme-amoled-rose.png) |

| Number row | PIN number pad | Updates |
| --- | --- | --- |
| ![Number row](docs/number-strip.png) | ![Number pad](docs/number-pad.png) | ![Updates card](docs/updates-card.png) |

The images above show the earlier release.

## What works

- A system-wide Android IME: letters, shift/caps, symbols, emoji, backspace,
  enter and a mic key in a familiar Gboard-style layout.
- **No dead gaps:** taps in the gaps between keys snap to the nearest key, with
  extra touch slop so a small finger drift does not cancel a press.
- **Clipboard** shows the current Android clip and a scrollable grid of recently
  pasted clips. Tap a card to paste or the keyboard icon to return to typing.
  History expires after an hour and is pruned on access. Sensitive clips are
  hidden and excluded from history. Turn off Recent clips to clear recent history.
- **Adaptive touch** adjusts shared letter boundaries using likely next letters
  and horizontal and vertical offsets for each key. Remember key positions
  saves aggregate offsets locally by orientation, size, alignment and overlapping
  thumb use. Switch it off for temporary calibration. Only the current word’s
  alternative spellings are kept in memory for tap-based suggestions. Glide typing
  combines swipe shape, word frequency, context and personal vocabulary.
- **Layout** adjusts row height (80–125%) and width (75–100%). Narrow layouts
  can sit on either side or in the centre. Small windows limit shrinking.
- **Offline suggestions** combine a small 8-bit neural network using up to four
  preceding English words with phrase frequencies and the spelling dictionary. Common
  real-word mix-ups appear as choices. Undo the same correction twice to keep
  the original for the lifetime of the keyboard service.
- **Learn words and phrases** is off by default. Enabling it saves up to 512
  local counts for words, phrases of up to three words and undone corrections. Passwords,
  number fields and editors requesting no personalised learning are excluded.
  Turning learning off pauses use of those counts. Reset learning clears
  them and saved tap offsets while preserving the personal dictionary.
- **Typing feel:** a 43k-word offline dictionary, word suggestions and
  next-word predictions, high-confidence autocorrect (including contractions
  such as `mightve → might've` and `liek → like`), a conservative two-edit pass
  for longer words, optional text shortcuts (`btw`, `idk`, `omw`), smart quotes,
  double-space period, nearest-key tiled hitboxes and two-thumb key presses.
  Gentle focuses on common fixes. Balanced also repairs missing spaces and
  common spelling errors. Strong considers more alternatives. Key feedback
  controls previews, vibration strength and duration, long presses and cursor
  travel. Holding backspace gradually speeds up deletion.
- Parakeet TDT-CTC 110M English, int8, running locally through sherpa-onnx and
  ONNX Runtime. Output is cased and punctuated.
- Dictation inserts at the cursor, adds at most one leading space, and offers an
  undo chip. Dictation settings can remove hesitations, interpret spoken
  punctuation and format sentences and paragraphs. With Voice commands enabled,
  say just “delete last word”, “new line” or “new paragraph” and tap stop.
  The personal dictionary can map a misheard phrase to the spelling you want.
  These changes are applied after recognition, without retraining Parakeet.
- Password fields disable the microphone automatically.
- **Appearance:** System, Light, Dark and true-black AMOLED modes with five
  accent palettes (mint, blue, violet, sunset, rose). Light accents are tuned
  for WCAG contrast; the keyboard and setup screen share the same palette.
- **Number row** shows 1–0 above the letters by default. It uses the
  same raised key style and 20% shorter than a letter row. It leaves the
  symbols and emoji pages unchanged. Off by default.
- **Number-only pad:** PINs get a 3×4 keypad. Phone and quantity fields get dedicated layouts
  with backspace and enter, no letters and no word suggestions. Voice typing is
  disabled there.
- **Long-press gestures:** hold a letter for accents (é, ñ, ü …), hold
  punctuation for alternatives, or slide across space to move the cursor.
  Swipe left on backspace to delete a whole word. Recently used emoji move to
  the front of the emoji page.
- **Sound and haptics:** independent key-click and vibration toggles, both on
  by default and skipped when you turn them off.
- Dictation stays in the toolbar with a level meter, cancel and stop. The
  keys remain usable. Optional spoken punctuation includes new lines and paragraphs.
- Compact height and rounded or square keys are available under Typing assistance.
- **Built-in updates:** an Updates card checks the project's GitHub releases
  once a day over HTTPS, shows the release notes, downloads the APK, verifies
  its SHA-256, and hands it to Android's installer. Auto-download is optional;
  Android always asks before installing. The check can be turned off.
- A setup screen that enables the keyboard, downloads the model (126 MB) with a
  SHA-256 check, grants the microphone and opens a test pad.
- A 100-check verification suite, including a physical Moto G85 acceptance gate
  and live update-channel checks.

## Try it on Android

Parakey is built for **Android 8.0+ (API 26) on arm64-v8a phones**. The Moto G85
(Android 16) is the reference device used for the live physical test, but the
same APK should work on most modern Android phones. No Google Play Services,
account or network connection is required after the one-time model download.
See [`docs/COMPATIBILITY.md`](docs/COMPATIBILITY.md) for the exact requirements
and OEM caveats.

1. Install the signed APK from the
   [latest release](https://github.com/SrihariPHS/parakey/releases/latest), or
   build it:
   ```bash
   ./gradlew :app:assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
2. Open **Parakey**, expand **Enable Parakey**, then tap **Enable keyboard**.
3. Tap **Choose keyboard** and pick **Parakey Keyboard**.
4. Tap **Download model**. The 126 MB Parakeet model is fetched from Hugging
   Face and checksum-verified. For development, `scripts/push-model.sh` pushes a
   local copy instead.
5. Allow the microphone and open the **Test pad**. Tap a field, then the mint
   mic on the keyboard.

The Moto G85 (Android 16, arm64-v8a) is the reference phone. Any Android 8.0+
arm64 device with ~300 MB of free RAM for the model should work. Other phones
are supported in principle; the physical verification gate in this repository
is tuned for the Moto G85.

## Build

Requirements: JDK 17+ (JDK 21 tested), Android SDK 35, build-tools 35.0.0.

```bash
export JAVA_HOME=/path/to/jdk
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

The debug APK is `app/build/outputs/apk/debug/app-debug.apk`. For a distributable
build, create `keystore.properties` and run `./gradlew :app:assembleRelease`;
the signed APK lands in `app/build/outputs/apk/release/`. The debug build adds
the verification hooks and must not be distributed. The model is not bundled;
the app downloads it on first run and stores it in its private external files
directory.

## Verification

```bash
python3 scripts/verify.py
```

The suite builds, installs and drives the real keyboard on the connected device.
It checks the build, IME registration, every key page, text insertion, password
privacy, ASR accuracy against six known WAV fixtures, latency, warm starts,
AudioRecord capture, rotation, all 20 theme/accent palettes, the optional
number row, the PIN number pad, long-press popups, long-press-space cursor
movement, sound/haptic toggles, monkey taps and the setup flow. Every check writes evidence to
`verification/report.json` and `verification/REPORT.md`.

- The committed report in [`verification/REPORT.md`](verification/REPORT.md)
  is the latest live run. Every user request is mapped to a check and an
  implementation in [`docs/TRACEABILITY.md`](docs/TRACEABILITY.md). **99/100** is achievable on the emulator: the only
  missing point is the physical Moto G85 gate.
- Typing is tested with seeded human profiles (precise/average/sloppy jitter,
  edge/gap taps, adjacent-key slips) plus a raw hitbox-corner gate, dictionary
  corrections and negative controls. See
  [`docs/VERIFICATION.md`](docs/VERIFICATION.md).
- Connect the Moto G85 over USB or wireless ADB and rerun to reach **100/100**.
- `--loop 3` reruns the suite until the threshold is met.

The five verification lanes used during development were build/privacy,
IME/keyboard, ASR/latency, real-life UX, and physical-device acceptance. The
harness is deterministic so the same lanes can be rerun by five parallel agents.

## Architecture

```
app/src/main/java/com/parakey/keyboard/
  MainActivity.kt            setup, model download, status, themes
  keyboard/KeyboardTheme.kt  4 theme modes, 5 accents, contrast-safe palettes
  TryActivity.kt             test pad / contact form / password field
  ParakeyImeService.kt       InputMethodService, dictation state, undo
  keyboard/KeyboardView.kt   custom-drawn keyboard and inline dictation controls
  keyboard/KeyboardLayout.kt key pages and weights
  voice/ParakeetEngine.kt    sherpa-onnx OfflineRecognizer (nemo_ctc)
  voice/AudioRecorder.kt     16 kHz PCM capture with level metering
  voice/ModelDownloader.kt   resumable HTTPS download + SHA-256
  voice/WavReader.kt         dependency-free WAV parser/resampler
  text/TextPostProcessor.kt  cleanup, capitalization, spacing
```

The IME is a plain `InputMethodService` with a custom `View`; there is no
Compose or AndroidX UI dependency. The native payload is the official
sherpa-onnx 2.0.1 AAR (`app/libs/`), which includes ONNX Runtime for
`arm64-v8a` and `x86_64`.

## Privacy and licences

- App code: Apache-2.0 (see `LICENSE`).
- Speech model: NVIDIA Parakeet TDT-CTC 110M, **CC-BY-4.0**. The int8 ONNX
  export is by VocaHQ. See `THIRD_PARTY_NOTICES.md`.
- sherpa-onnx: Apache-2.0. ONNX Runtime: MIT.
- No analytics, ads or telemetry. Network requests are limited to the one-time
  model download and the optional update check against
  `api.github.com/repos/SrihariPHS/parakey`. Dictation never touches the
  network. Update APKs are accepted only from this repository's release
  downloads and must match the published SHA-256.
- The update installer uses Android's standard package installer; Parakey asks
  for the `REQUEST_INSTALL_PACKAGES` permission and never installs silently.

## Development helpers

```bash
scripts/fetch-model.sh       # download model + tokens with SHA checks
scripts/push-model.sh        # push model into the debug app
scripts/verify.py            # 100-check live suite
scripts/verify.py --loop 3   # loop until the 99/100 threshold
```

Debug builds expose a `DebugReceiver` and `SelfTestActivity` for the harness.
They are absent from release builds.
