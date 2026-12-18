# Nuvio Sift for iPhone and iPad

This folder is the iPhone / iPad app of **Nuvio Sift**. It is based on [NuvioMedia/NuvioMobile](https://github.com/NuvioMedia/NuvioMobile) (Kotlin Multiplatform and Compose Multiplatform, playback through MPVKit).

- **Download and install** (IPA, SideStore / AltStore source): see the [main README](../README.md).
- **Developer notes:** [HANDOFF.md](HANDOFF.md) (iPhone history and file map) and the root [HANDOFF.md](../HANDOFF.md) (current state, CI, rules).

## Build it yourself
The IPA is built on a macOS `xcode-27` runner by the root workflow `.github/workflows/sift-ios-build.yml`:
```
cd NuvioMobile
scripts/prepare-ios-dependencies.sh
scripts/build-ios-ipa.sh
```
Unit tests run anywhere with a JDK: `./gradlew :composeApp:testAndroidHostTest`.

License: GPL-3.0 (see [LICENSE](LICENSE)).
