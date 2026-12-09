# Adlha

A video editor for Android: merge clips (e.g. Snapchat's split recordings), trim, split, speed,
volume, rotate and mirror, transitions, canvas shapes with a blurred background, filters and
colour adjustments, text and stickers with keyframe animation, picture-in-picture and green screen,
music and voiceover, undo/redo and auto-saved drafts. Export to MP4 (up to 4K, 24/30/60 fps) or GIF,
straight into the Gallery.

Built with Kotlin, Jetpack Compose and [Media3](https://developer.android.com/media/media3)
(CompositionPlayer for the live preview, Transformer for export — the same composition drives both,
so the preview matches the result). Requires Android 10+.

## Get the app

Every push to `main` builds the APK (**Build & test** workflow). Download it from the run, or from
**Releases**.

## Project structure

```
app/src/main/java/com/adlha/app/
├── MainActivity.kt           Home ⇄ editor navigation
├── model/                    Pure Kotlin, unit-tested
│   ├── Project.kt            The project: clips, layers, audio, canvas
│   ├── ProjectEdits.kt       Every edit as a function Project → Project
│   ├── Keyframes.kt          Keyframe interpolation
│   ├── Filters.kt            Filter presets and colour-matrix maths
│   ├── TransitionTiming.kt   Where transitions happen
│   ├── History.kt            Undo / redo
│   └── ProjectJson.kt        Drafts as JSON
├── engine/                   Media3 rendering
│   ├── CompositionFactory.kt Project → Media3 Composition (preview and export)
│   ├── ColorEffect.kt        Filters/adjustments on the GPU (read live)
│   ├── ChromaKeyEffect.kt    Green screen shader
│   ├── TransitionEffects.kt  Fade / flash / zoom / slide / spin
│   ├── LayerOverlay.kt       Text & stickers with keyframes
│   ├── LayerBitmaps.kt       Draws text, emoji and pictures
│   ├── AudioGain.kt          Volume and fades
│   ├── Exporter.kt           MP4 and GIF export
│   ├── GifEncoder.kt         GIF encoder (palette, dithering, LZW)
│   ├── GallerySaver.kt       Saves to the Gallery, open/share
│   ├── MediaProbe.kt         Reads size/length/rotation of picked files
│   └── Thumbnails.kt         Timeline and draft thumbnails
├── data/                     Drafts on disk, importing media, voice recording
├── editor/EditorViewModel.kt Editor state, live preview, undo, autosave, export
└── ui/                       Compose screens: home, editor (preview, timeline, toolbar, panels, export)

app/src/test/                 JVM unit tests (edits, keyframes, filters, JSON, undo, GIF, transitions)
app/src/androidTest/          On-device tests with real phone videos (assets/media):
                              EngineTest exports files and checks pixels/length/sound,
                              UiFlowTest walks through the app like a user, with screenshots
scripts/run-device-tests.sh   Runs the device tests on an emulator and collects output
.github/workflows/            build-apk.yml (unit tests + APK), device-tests.yml (emulator)
```

## Development

JDK 17 and the Android SDK (or Android Studio).

```bash
./gradlew testDebugUnitTest          # unit tests
./gradlew assembleRelease            # APK in app/build/outputs/apk/release/
./gradlew connectedDebugAndroidTest  # device tests on a connected phone/emulator
```

Screenshots and frames from the latest device-test run are on the `test-results` branch.

The APK is signed with a shared development key (`app/debug.keystore`, not secret) so updates
install over each other. For Google Play, set `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`.
