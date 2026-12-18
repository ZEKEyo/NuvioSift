# Nuvio Sift for Android TV

This folder is the Android TV app of **Nuvio Sift**. It is based on [NuvioMedia/NuvioTV](https://github.com/NuvioMedia/NuvioTV).

- **Download, install guide and features:** see the [main README](../README.md).
- **Developer notes:** [HANDOFF.md](HANDOFF.md) (Android TV history and file map) and the root [HANDOFF.md](../HANDOFF.md) (current state, CI, rules).

## Build it yourself
```
cd NuvioTV
cp local.example.properties local.properties   # then set sdk.dir and your keys
./gradlew :app:assembleFullRelease
```
CI builds this folder with the root workflow `.github/workflows/sift-build.yml`. The `.github/` folder inside `NuvioTV/` is upstream's and does not run.

License: GPL-3.0 (see [LICENSE](LICENSE)).
