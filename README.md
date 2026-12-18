<div align="center">

  <img src="assets/brand/nuvio-sift.png" alt="Nuvio Sift" width="480" />

  <p>
    <a href="https://nuvio.tv">Nuvio</a> with a built-in family filter, for Android TV / Google TV, iPhone / iPad and Windows, by <strong>ZEKEyo</strong>.
    <br />
    It censors profanity in any subtitle and mutes only the profanity word in the audio, finds the English subtitles
    <br />
    that match what a dub actually says, and skips or hides nudity and sex scenes.
  </p>

  **[Get Sift](#get-sift) · [Features](#flagship-features) · [Install](#install-on-android-tv) · [Sift website](https://sift-nuvio.vercel.app) · [Sift subtitles addon](https://sift-nuvio.vercel.app/configure) · [Original Nuvio](https://nuvio.tv)**

</div>

> This is an unofficial community fork. It is not made or supported by the Nuvio team. Please report problems with Sift here, not to Nuvio.

## Get Sift

Every Sift app is built and released from this one repository.

| Platform | Status | Download | Updates |
|---|---|---|---|
| **Android TV / Google TV** | Available | [`nuvio-sift.apk`](https://github.com/ZEKEyo/NuvioSift/releases/latest) ([install guide](#install-on-android-tv)) | [Obtainium](#install-on-android-tv) or the in-app updater |
| **iPhone / iPad** | Available | [`nuvio-sift.ipa`](https://github.com/ZEKEyo/NuvioSift/releases/tag/ios-latest), sideload with LiveContainer, SideStore, AltStore or Sideloadly | SideStore / AltStore source: `https://github.com/ZEKEyo/NuvioSift/releases/download/ios-latest/sidestore.json` |
| **Windows PC** | Early preview | `NuvioSift-Windows-x64.msi` from the newest [`desktop-sift-N` release](https://github.com/ZEKEyo/NuvioSift/releases) | The in-app updater |
| **Any Nuvio app or Stremio** | Available | [Sift subtitles addon](#the-sift-subtitles-addon): censored subtitles, no muting | Automatic |
| **Apple TV** | Planned (looking for a tester with an Apple TV) | | |

Each app installs next to the official Nuvio app, under its own name, **Nuvio Sift**. Sign in with your normal Nuvio account: your addons, history and sync come with you.

## Flagship features

### 1. Profanity filter
- **Censors subtitles:** profanity in any subtitle (built-in tracks, addon subtitles, or the Sift addon) shows as `****`.
- **Mutes only the profanity word:** the app listens to the audio a few seconds ahead of playback, recognizes the speech on the device itself, and silences just the word, with a short fade so there's no click.
- **Never lets profanity slip through:** if a word can't be placed exactly, the line around it is muted instead.
- **Catches profanity the subtitles leave out** (optional "listen to everything" mode), and works with subtitles turned off.
- **Private:** speech recognition runs on your device. No audio leaves it.

### 2. Dubtitles
Watching an English dub, most English subtitles are translations of the original audio and don't match what's said. Sift finds the ones that do.
- **Scores every English subtitle** against the dub (addon subtitles, subtitles built into the file, and more) and shows *Dubtitle: matches 91%*, best match first.
- **Switches and syncs on its own** when one matches 80%+ and clearly beats the subtitle showing.
- **AI Auto-Dubtitle:** when nothing matches, writes subtitles live from what the on-device speech model hears. On regular movies and TV the same thing is offered as **AI Live Captions**.
- **Dub sources first for anime:** Dual Audio / Dub releases of the episode you opened are listed first.

### 3. Scene skipping
- **Finds nudity and sex scenes** from the shared Sift scene hub, community skip files (MovieContentFilter, VideoSkip), subtitle clues, and scenes you flag yourself while watching.
- **Three ways to handle them:** **Ask** (Skip / Hide / Show, shown ahead of the scene), **Auto-skip** (jumps past it and shows the dialogue you missed), or **Hide screen & mute**.
- **On Windows:** optional on-device visual detection, and scenes found on the PC can be sent to the hub and to a Sift TV on the same Wi-Fi.

### Also included
Source sorting and badge filters, Last used source and subtitle carried from episode to episode, Dead Link Skip (a source that fails to load moves on to the next one), smart search ("korean thriller", "90s sci-fi", an actor's name), Advanced Discover, a phone ↔ TV remote over Wi-Fi, and **Settings → Nuvio Sift** with **Use recommended settings**.

## Install on Android TV

You need an Android TV / Google TV device and, for the first install, a PC on the same Wi-Fi.

**Easiest, with automatic updates (Obtainium):**
1. Install [Obtainium](https://github.com/ImranR98/Obtainium/releases) on your TV (`app-arm64-v8a-release.apk`; use `armeabi-v7a` if that fails). See [Installing an APK with adb](#installing-an-apk-with-adb).
2. In Obtainium, choose **Add App**, enter `https://github.com/ZEKEyo/NuvioSift`, then **Add** and **Install**.
3. New versions show up in Obtainium; select **Update** to install them.

**Or install the APK directly:** download `nuvio-sift.apk` from [the latest release](https://github.com/ZEKEyo/NuvioSift/releases/latest) and install it with adb.

Each TV release has two files: `nuvio-sift.apk` (the full edition, recommended) and `playstore-backup-nuvio-sift.apk` (the Play Store edition: no plugins, trailers open outside the app). They install over each other, keeping your settings.

**Set it up:**
1. Open **Nuvio Sift** and sign in with the QR code (your Nuvio account), or continue without an account.
2. Go to **Settings → Nuvio Sift**, select **Use recommended settings**, then **English speech model → Download** (one time).
3. Optional: add the [Sift subtitles addon](#the-sift-subtitles-addon).

<p><img src="assets/screenshots/sift-settings-1.png" width="49%" alt="Sift settings, part 1" /> <img src="assets/screenshots/sift-settings-2.png" width="49%" alt="Sift settings, part 2" /></p>

**Weaker devices** (2 GB of RAM or less): keep **Listen to everything** and **Double-check mutes** off. If playback still stutters, turn off **Listen for expected profanity**, then **Listen to the audio** (whole lines are muted instead).

### Installing an APK with adb
1. On the TV: **Settings → System → About**, select **Android TV OS build** 7 times. Then **Settings → System → Developer options**: turn on **USB debugging** (and **Wireless debugging** if it's there).
2. On your PC, download [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools), unzip it, and open a terminal in that folder.
3. Connect:
   - Newer Google TVs: **Developer options → Wireless debugging → Pair device with pairing code**, then run `adb pair IP:PORT` (enter the code), then `adb connect IP:PORT` using the port on the main Wireless debugging screen.
   - Older TVs: `adb connect TV-IP` and approve the prompt on the TV.
4. `adb install path/to/nuvio-sift.apk`

## Install on iPhone / iPad

The iPhone build is unsigned, so you sideload it.
- **SideStore / AltStore:** add the source `https://github.com/ZEKEyo/NuvioSift/releases/download/ios-latest/sidestore.json` and install **Nuvio Sift**. New builds show up as updates.
- **LiveContainer or Sideloadly:** download `nuvio-sift.ipa` from the [`ios-latest` release](https://github.com/ZEKEyo/NuvioSift/releases/tag/ios-latest).

It uses its own app id (`com.nuvio.app.sift`), so it installs next to regular Nuvio.

## Install on Windows (early preview)

Download `NuvioSift-Windows-x64.msi` from the newest `desktop-sift-N` release on the [Releases page](https://github.com/ZEKEyo/NuvioSift/releases) and run it. It installs as **Nuvio Sift**, next to regular Nuvio Desktop, and updates itself from this repository.

## The Sift subtitles addon

Works in **any** Nuvio app (including the official ones) and in Stremio. It gives you OpenSubtitles subtitles with the profanity censored, and marks each word so the Sift apps can mute it even without listening.

Open **https://sift-nuvio.vercel.app/configure**, choose your options, copy the URL, and add it in Nuvio under **Settings → Addons**. Its code is in [`sift-addon/`](./sift-addon).

## Repository layout

| Folder | What it is | Built by |
|---|---|---|
| [`NuvioTV/`](./NuvioTV) | Android TV app (from [NuvioMedia/NuvioTV](https://github.com/NuvioMedia/NuvioTV)) | `.github/workflows/sift-build.yml` → release `sift-N` |
| [`NuvioMobile/`](./NuvioMobile) | iPhone / iPad app, Kotlin Multiplatform (from [NuvioMedia/NuvioMobile](https://github.com/NuvioMedia/NuvioMobile)) | `.github/workflows/sift-ios-build.yml` → release `ios-sift-N` and `ios-latest` |
| [`NuvioDesktop/`](./NuvioDesktop) | Windows app, Kotlin Multiplatform (from [NuvioMedia/NuvioDesktop](https://github.com/NuvioMedia/NuvioDesktop)) | `.github/workflows/sift-desktop-build.yml` → pre-release `desktop-sift-N` |
| [`sift-addon/`](./sift-addon) | The Sift website, subtitles addon, dubtitle cache and scene hub (Vercel) | Deployed by hand |
| [`scripts/`](./scripts) | Helper scripts for the whole repo (desktop runtime download, running the desktop app) | |

Each app builds only when a push to `dev` changes its own folder. Docs-only commits use `[skip ci]`.

## Make your own copy

Everything builds on GitHub; you don't need Android Studio or Xcode.
1. **Fork** this repository and enable **Actions** in your fork.
2. Optional: add a `TMDB_API_KEY` repository secret (a free key from themoviedb.org) to turn on smart search, discover and actor search.
3. Push a change to `dev`, or open **Actions** and run a workflow. The builds appear under **Releases**.

Notes:
- Android builds are signed with the key in `.github/sift-signing.jks`, so updates install over each other. It's public, which is fine for personal use; for your own fork you can replace it and update the passwords in `.github/workflows/sift-build.yml`.
- The Windows build downloads `libmpv-2.dll` (115 MB, too big for plain git) from this repository's `desktop-runtime` release. To run the desktop app from source, use `scripts/run-desktop.ps1`.
- Sign-in uses Nuvio's official server with its public ("publishable") app key, like other Nuvio forks.

## Known issues

- **Huge 4K remuxes (60+ GB) can stall on Wi-Fi**, in this app and official Nuvio alike. On Android TV, in **Settings → Playback → Buffer & Network**, turn on **ExoPlayer Native Memory**, **Custom Playback Buffers** and **Parallel Connections**, or pick a smaller source.
- **Picture-based subtitles** (PGS/VobSub) can't be censored on screen; use **Listen to everything** to still mute profanity.
- The speech model is **English only**.
- Passthrough audio to a soundbar or receiver can't be muted word by word; turn passthrough off if profanity gets through.

## Credits and license

Built on [Nuvio TV](https://github.com/NuvioMedia/NuvioTV), [Nuvio Mobile](https://github.com/NuvioMedia/NuvioMobile) and [Nuvio Desktop](https://github.com/NuvioMedia/NuvioDesktop) by the Nuvio team. Licensed under the [GNU General Public License v3.0](./LICENSE), like Nuvio.
