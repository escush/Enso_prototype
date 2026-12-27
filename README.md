# Enso

English | [한국어](README.ko.md)

Enso is an Android browser that syncs with [Zen Browser](https://zen-browser.app) on your PC. It runs on Gecko, the engine behind Firefox. The app is available in English and Korean.

**[Download Enso 0.18](https://github.com/escush/Enso_prototype/releases/latest)** or visit [enso.timmnery.com](https://enso.timmnery.com).

> Unofficial. Enso isn't made by or affiliated with Zen Browser or Mozilla.

| Spaces | Glance | Floating video | Split view |
|:-:|:-:|:-:|:-:|
| <img src="docs/spaces.webp" width="137" alt="Spaces and pinned tabs in a panel that slides up from the bottom"> | <img src="docs/glance.webp" width="137" alt="A link opened in Glance on top of the current page"> | <img src="docs/pip.webp" width="137" alt="A small video floating over a page"> | <img src="docs/split.webp" width="293" alt="Two pages side by side on an unfolded Galaxy Z Fold"> |

## New in 0.18

What changed since 0.15:

- **Video player:** fills the screen and responds to gestures. YouTube keeps its own player
- **Video downloads:** save a video in one of the qualities the site offers. YouTube isn't supported
- **Chromecast:** play web videos on your TV. For YouTube, Enso opens the YouTube app to cast from
- **Web apps:** install a site and it opens on its own, without the address bar
- **Side-by-side links:** press and hold a link to open it next to the page you're on
- **Start page:** clock, search box, pinned and frequent sites, and your own photo as the background
- **Wallpaper colors:** match your phone's Material You palette on Android 12 or later, with a themed app icon
- **Display:** dark pages, separate page zoom and text size, a choice of fonts, and a different button layout for each screen
- **Closer to Zen:** settings now sync with Zen on your PC, and the mobile space holds the tabs you use on your phone
- **Less memory:** tabs you aren't viewing are unloaded, then reopen where you left off

## Features

- **From Zen:** Spaces, Essentials, pinned tabs, folders, split view, Glance, Boosts, compact mode and Zen's keyboard shortcuts
- **Sync with Zen on your PC:** tabs and Spaces, settings, bookmarks, passwords and Link Library (saved links)
- **Security:** secret tabs with a fingerprint lock, tracking protection, app lock, and Bitwarden for logins and passkeys
- **Foldables:** a phone layout when folded and a desktop layout when unfolded. Half-folded, the video sits on top and the controls below
- **Everyday use:** ad blocking on by default, extensions, translation, a PDF viewer and a floating video you can resize

## Install

You need a 64-bit (arm64) phone with Android 8.0 or later.

1. On your phone, download the APK from [Releases](https://github.com/escush/Enso_prototype/releases/latest).
2. Open the file and install it. If Android asks, allow your browser or file app to install apps.

Enso doesn't tell you about new versions. To get an email or notification from GitHub, choose **Watch → Custom → Releases** at the top of this page. Installing a new version over the old one keeps your tabs and settings.

For an older 32-bit phone, you can build Enso yourself with `-Pabi=armeabi-v7a`.

## Connect to Zen

Enso changes the same synced data that Zen uses, so back up your Zen profile first.

1. On your PC, open Zen and go to **Settings → Sync**. Sign in to your Mozilla account, or create one for free.
2. Click **Connect another device**. A QR code appears.
3. In Enso, open **Settings → General → Sync with Zen on PC** and scan the code.
4. Confirm once on the PC and once on the phone.

The first sync brings over your list from Zen. Tabs that were already on your phone move to the mobile space. After that, changes sync both ways. To see your unpinned tabs on both devices as well, turn on **Sync unpinned tabs too**.

## Security and privacy

Enso has no servers of its own and sends no usage data, crash reports or advertising IDs. Synced data is encrypted on your phone before it goes to Mozilla's servers. [SECURITY.md](SECURITY.md) covers the engine version, how to verify the installer and how to report a security issue.

## Report a bug

[Open an issue](https://github.com/escush/Enso_prototype/issues) in English or Korean. Please include your phone model, Android version and Enso version.

## Build from source

You need JDK 21, Android SDK 37.2 and Gradle 9.9.1. The repository doesn't include a Gradle wrapper.

```bash
gradle :core:test :app:assembleRelease
```

The APK is written to `app/build/outputs/apk/release/`.

- **The signing key isn't in this repository.** Without one, the build produces an unsigned APK. To sign it, put your own keystore and a `signing.properties` file (`file`, `alias`, `password`) in the root folder, and never commit them. Android won't install an APK signed with a different key over the official one.
- To get engine security updates, raise the `mozilla` version in `app/build.gradle.kts`. `python3 tools/engine.py` checks for a newer engine, and `--write` updates the number.
- `tools/ready.sh` prepares the finished APK for a faster first start and signs it again.

| Folder | Contents |
|---|---|
| `app/` | Screens and features |
| `core/` | Sync with Zen: record format, encryption and conflict handling |
| `tools/` | Translation check, engine check and APK finishing |

The code and its comments are in Korean. Interface text is written as `L("...")` in Korean, with the English in `app/src/main/res/raw/en.txt`, one `Korean<tab>English` pair per line. After changing any text, check for missing pairs:

```bash
python3 tools/words.py
```

## Open source

Enso is released under the [Mozilla Public License 2.0](LICENSE). It uses:

- Mozilla GeckoView and Android Components: MPL 2.0
- Color calculation from Zen Browser: MPL 2.0
- Ionicons: MIT
- Ad blocking, downloaded separately by the app: uBlock Origin, EasyList and filterslists-KO, all GPL 3.0
