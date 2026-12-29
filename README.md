# Viewer

Opens photos, videos, music, PDFs and text. Part of [System Replacements](https://github.com/SystemReplacements/SystemReplacements).

## Build

```bash
./gradlew assembleGithubRelease    # JDK 17, Android SDK 35 (self-updating build)
./gradlew assembleFdroidRelease    # F-Droid build: no updater, unsigned
```

The APK is in `app/build/outputs/apk/`. `common/` is the settings screen, theme and
updater shared by all System Replacements apps.

Updates are published on the `updates` branch; the app checks it and updates itself.

## License

GPL-3.0, see LICENSE. Privacy policy: [PRIVACY.md](PRIVACY.md). Terms of use: [TERMS.md](TERMS.md).
