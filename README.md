# Viewer

Opens photos, videos, music, PDFs and text. Part of [System Replacements](https://github.com/SystemReplacements/SystemReplacements).

## Build

```bash
./gradlew assembleGithubRelease    # JDK 17, Android SDK 35 (the build System Replacements installs)
./gradlew assembleFdroidRelease    # F-Droid build: no updater, unsigned
```

The APK is in `app/build/outputs/apk/`. `common/` is the settings screen, theme and
updater shared by all System Replacements apps.

Builds are published on the `updates` branch; the [System Replacements](https://github.com/SystemReplacements/SystemReplacements) app installs and updates them.

## License

GPL-3.0, see LICENSE. Privacy policy: [PRIVACY.md](PRIVACY.md). Terms of use: [TERMS.md](TERMS.md).
