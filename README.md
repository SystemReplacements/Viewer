# Viewer

Opens photos, videos, music and documents, with a two-button start screen (Create new, Open file)
and no list of recent files. Part of [System Replacements](https://github.com/SystemReplacements/SystemReplacements).

Based on [Omnitext](https://github.com/hikashop-nicolas/omnitext) (MIT; its README is in
OMNITEXT_README.md, changes in NOTICE.md). Added here: the native start screen
(`android/app/src/main/java/org/sysreplace/viewer`), the shared settings and updater (`common/`)
and its own icon.

## Build

`npm ci && npm run build && npx cap sync android`, then
`cd android && OMNITEXT_NO_PDF_ENGINE=1 ./gradlew assembleGithubRelease` (JDK 21;
`assembleFdroidRelease` for the F-Droid build, without the self-updater).

## License

Omnitext's code: MIT (LICENSE). `common/`: GPL-3.0, like the other System Replacements apps.
Privacy: PRIVACY.md. Terms: TERMS.md.
