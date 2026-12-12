# Unchuko

**Unchuko** is a personal, open-source Android app for downloading videos and music from various media sites. Built with privacy in mind, it stores cookies encrypted, requires no accounts, and includes no ads, analytics, or tracking. Download what you want, play it offline, and keep it organized — all on your device.

## Features

- **Download videos and music** from various media sites via yt-dlp — share a link to Unchuko or paste it in the app
- **Playlists and albums** — pick songs from the list; each one keeps its thumbnail
- **Multi-format support** with quality presets and trim options; formats your phone can't play are marked
- **Video player** with fullscreen, swipe gestures, picture-in-picture and a mini player
- **Background audio player** with a play queue and live notification controls
- **Library** in grid or list view, with search, smart folders and multi-select (play as a queue, add to queue, hide, delete)
- **Import existing downloads** after a reinstall, labelled by their source with thumbnails
- **Download queue** with Pause all / Resume all, Wi-Fi only, and clear failure details
- **Automatic yt-dlp updates** so downloads keep working when sites change
- **Music tagging** (embed metadata and thumbnails)
- **Clipboard detection** for quick links
- **App lock** with PIN or biometric authentication, and a hidden vault
- **Encrypted cookie vault** for sites you choose to sign in to
- **Themes and app icons** — light, dark and Pure Black (OLED); Light, Mono and Sunset icons
- **No accounts, no ads, no tracking**

Requires Android 8.0 or newer.

## Privacy

Unchuko is designed with privacy as a core principle:

- **No accounts or sign-ins** (except for media sites you choose to authenticate with)
- **No ads or tracking**
- **No analytics or crash reporting services**

### Network Destinations

Unchuko only connects to:

- **Video sites you download from** (via yt-dlp), and their image servers for thumbnails (e.g. `i.ytimg.com`)
- **GitHub** — app & yt-dlp updates:
  - `api.github.com`
  - `github.com`
  - `objects.githubusercontent.com`
  - `release-assets.githubusercontent.com`
- **Nothing else** — no analytics, ads, or tracking

All cookies are stored encrypted using Android Keystore. They are only written in plain text to a temporary file during a download, then immediately deleted.

## Installation

### Via Obtainium (Recommended)

[Obtainium](https://github.com/ImranR98/Obtainium) automatically updates apps directly from GitHub Releases.

1. Install Obtainium from [F-Droid](https://f-droid.org/packages/dev.imranr.obtainium.fdroid/) or [GitHub](https://github.com/ImranR98/Obtainium/releases)
2. Add Unchuko in Obtainium:
   - Repository URL: `https://github.com/unchuko/utility`
   - Obtainium will detect releases and notify you of updates

### Manual Download

Download the latest APK from the [Releases](https://github.com/unchuko/utility/releases) page.

## Verifying the APK

To verify the APK signature and certificate SHA-256:

```bash
apksigner verify --print-certs unchuko-v1.1.2-arm64-v8a.apk
```

**Signing certificate SHA-256:** `BA:BD:77:BD:CD:86:42:78:E3:93:4F:9A:25:EC:AA:6F:E0:12:60:59:29:2A:41:8D:F5:59:80:CD:D4:AD:3C:98`

Releases from 1.1.0 on are signed with this certificate. Versions 1.0.x used a different key, so uninstall them once before installing 1.1.0.

## Building from Source

### Prerequisites

- JDK 17
- Android SDK with API 37

### Build Steps

1. Clone the repository:
   ```bash
   git clone https://github.com/unchuko/utility.git
   cd utility
   ```

2. Build debug APK:
   ```bash
   ./gradlew assembleDebug
   ```
   The APK will be in `app/build/outputs/apk/debug/`.

3. Run tests:
   ```bash
   ./gradlew testDebugUnitTest
   ```

### Release Build

To build a release APK, you need to set up signing:

1. **Create a keystore** (one-time setup):
   ```bash
   keytool -genkeypair -v -keystore unchuko.jks -keyalg RSA -keysize 4096 -validity 10000 -alias unchuko
   ```
   Follow the prompts to set passwords. Keep this file and passwords **secure and backed up**.

2. **Set environment variables**:
   ```bash
   export UNCHUKO_KEYSTORE_FILE=/path/to/unchuko.jks
   export UNCHUKO_KEYSTORE_PASSWORD=<your keystore password>
   export UNCHUKO_KEY_ALIAS=unchuko
   export UNCHUKO_KEY_PASSWORD=<your key password>
   ```

3. **Build release APK**:
   ```bash
   ./gradlew assembleRelease
   ```
   The signed APKs will be in `app/build/outputs/apk/release/`.

### GitHub Actions Setup

For automated releases via GitHub Actions, set these secrets in your repository:

- `UNCHUKO_KEYSTORE_B64` — Base64-encoded keystore file:
  ```bash
  base64 -i unchuko.jks | pbcopy  # macOS
  base64 -w 0 unchuko.jks         # Linux
  ```
- `UNCHUKO_KEYSTORE_PASSWORD` — Your keystore password
- `UNCHUKO_KEY_ALIAS` — `unchuko` (or your chosen alias)
- `UNCHUKO_KEY_PASSWORD` — Your key password

Push a tag starting with `v` (e.g., `v1.0.0`) to trigger a release build.

## License

Unchuko is licensed under the **GNU General Public License v3.0 or later** (GPL-3.0-or-later).

See [LICENSE](LICENSE) for details.

## Credits

Unchuko is built on the shoulders of these excellent open-source projects:

- **[yt-dlp](https://github.com/yt-dlp/yt-dlp)** — The core media downloader
- **[youtubedl-android](https://github.com/JunkFood02/youtubedl-android)** — Android wrapper for yt-dlp
- **[FFmpeg](https://ffmpeg.org/)** — Media processing and conversion
- **[Seal](https://github.com/JunkFood02/Seal)** — Design inspiration and patterns
- **[Inter font](https://rsms.me/inter/)** — Licensed under the SIL Open Font License
- **[Media3](https://github.com/androidx/media)** — Audio and video player

Thank you to all contributors and maintainers of these projects.
