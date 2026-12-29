# SR Viewer

SR Viewer is a modified version of **Omnitext** (https://github.com/hikashop-nicolas/omnitext),
commit da72eb1d88712538afe70a88f98c49f5c878200c, released under the MIT License (see `LICENSE`,
kept unchanged). Changes for System Replacements:

- The start screen shows only two buttons: **Create new** and **Open file**.
- No recent-files list and no remembered reading positions are ever stored.
- Package id `org.sysreplace.viewer`, app name and in-app header "Viewer", so it installs beside Omnitext.

## Building

Heavy, so do it on its own (nothing else building). Needs Node 22+ and JDK 21.

```bash
cd replacements/omnitext
export NODE_OPTIONS=--max-old-space-size=3072 OMNITEXT_NO_PDF_ENGINE=1
npm ci --ignore-scripts      # then build the GitHub dependencies (their "prepare" step was skipped)
npm run build && npx cap sync android
cd android && JAVA_HOME=/path/to/jdk-21 ./gradlew assembleRelease --no-daemon
```

`OMNITEXT_NO_PDF_ENGINE=1` leaves out the Rust/wasm PDF editing and PowerPoint engines: PDFs still open
in the PDF.js viewer. The manager bundles the APK automatically once it exists.
