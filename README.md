# GIF Studio

Turn videos into GIFs and edit them on your phone: **merge clips** (e.g. Snapchat's split
recordings), trim, crop, zoom, 14 filters, colour adjustments, captions, images/stickers,
speed and boomerang. Save as a high-quality GIF or MP4 video.

The same editor runs in two places:

- **Web** – open `web/index.html` from any web server (works on iPhone and Android browsers).
- **Android app** – a small native shell around the same files, built automatically into an APK.

## Get the Android app

Every push to `main` runs the **Build APK** workflow. When it finishes, open
**Releases** on GitHub and download **GIF-Studio.apk** on your phone.

To install: open the APK, allow "install unknown apps" for your browser or Files app if
asked, then tap **Install**. Requires Android 10 or newer.

## Project structure

```
.
├── web/                         The editor (HTML, CSS, JavaScript modules) — single source of truth
│   ├── index.html               Page markup
│   ├── icon.svg                 App icon
│   ├── css/app.css              All styles (design tokens at the top)
│   ├── fonts/                   Outfit font files, bundled so it works offline
│   └── js/
│       ├── main.js              Entry point: opens videos, keeps screens in sync
│       ├── core/                Shared basics
│       │   ├── state.js         All editing choices (one object)
│       │   ├── events.js        Tiny publish/subscribe hub between modules
│       │   └── utils.js         DOM and formatting helpers
│       ├── media/               Videos and the merged timeline
│       │   ├── timeline.js      Clip list, ordering, timeline ↔ clip time
│       │   ├── video.js         Loading, probing and seeking <video> elements
│       │   └── player.js        Gap-free playback across clips (two-element player)
│       ├── render/              Drawing a frame
│       │   ├── renderer.js      WebGL: crop, zoom, mirror, colour, vignette, grain
│       │   ├── filters.js       Filter presets and adjustment maths
│       │   ├── geometry.js      Output shape, crop area, export sizes
│       │   ├── overlays.js      Captions and image overlays
│       │   └── compose.js       Puts a finished frame together
│       ├── export/
│       │   ├── gif-encoder.js   GIF encoder (palette, dithering, LZW) — pure, unit-tested
│       │   └── exporters.js     Renders the timeline to GIF or video
│       ├── platform/
│       │   └── save.js          Saving: Android Gallery, Claude page, or browser download
│       └── ui/                  Screens and controls
│           ├── preview.js       Live preview, playback loop, touch gestures
│           ├── trim.js          Trim bar
│           ├── thumbnails.js    Film strip and filter previews
│           ├── tabs.js          Bottom tab bar
│           ├── busy.js          Progress overlay
│           ├── export-sheet.js  Export options
│           ├── result.js        Result sheet (save / share)
│           └── panels/          One file per tool tab: clips, filters, adjust, crop, text, images, speed
├── android/                     Native Android shell (Gradle project)
│   └── app/
│       ├── build.gradle         Bundles ../../web as the app's assets
│       ├── debug.keystore       Shared development signing key (not secret)
│       └── src/main/            Manifest, MainActivity.java, icons and theme
├── tests/
│   └── gif-encoder.test.js      Encoder tests (decodes the output and checks it)
├── scripts/check-syntax.js      Parses every module (run in CI)
├── package.json                 npm scripts: test, check, serve
└── .github/workflows/build-apk.yml   CI: check → test → build APK → publish release
```

## Development

Requires Node.js 20+ (for tests) and, for the Android app, JDK 17 + Android SDK
(or just let GitHub build it).

```bash
npm run serve      # open http://localhost:8080 (ES modules need a web server, not file://)
npm test           # GIF encoder tests
npm run check      # syntax-check every module

cd android && ./gradlew assembleRelease   # APK in android/app/build/outputs/apk/release/
```

### How it fits together

1. **Opening videos** – `main.js` reads each file (`media/video.js`), sorts the clips by
   recording time, then by name (`media/timeline.js`), and lays them end to end.
2. **Preview** – `ui/preview.js` plays the timeline with a `TimelinePlayer`, which keeps
   the next clip loaded in a second `<video>` so clips switch without a gap.
   Every frame goes through `render/compose.js`: WebGL look → images → caption.
3. **Export** – `export/exporters.js` uses a second player:
   - **GIF**: seeks frame by frame, renders, then `gif-encoder.js` builds a 256-colour
     palette per frame (median cut, optional dithering) and compresses it with LZW.
   - **Video**: plays in real time into a `MediaRecorder` (MP4 where supported, else WebM),
     with sound.
4. **Saving** – `platform/save.js` picks the right way to save for where the editor is running.

### Publishing to Google Play (optional)

Release builds use the shared development key unless these environment variables are set,
for example from GitHub Actions secrets: `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`.
