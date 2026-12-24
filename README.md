# APK Extractor

Offline Android utility for copying installed APKs from the current Android profile.
Android 11 (API 30) minimum; compiled and targeted at Android 17 (API 37).

## Build

Open the project root in Android Studio with Android Gradle Plugin 9.3.1 support.
Use JDK 17, Android SDK Platform 37.0 and Build Tools 36.0.0. Set `JAVA_HOME`
and `ANDROID_HOME` for the terminal, or configure the SDK in Android Studio.
The wrapper uses Gradle 9.5.0. The September 2026 Compose BOM works with
SDK 37.0; the December BOM requires 37.1.

```sh
./gradlew assembleDebug
./gradlew testDebugUnitTest lintDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk` for testing. The debug
build uses a development signing key. The first build needs access to Gradle
and Maven repositories. The installed utility has no Internet permission.

## GitHub releases

Pushing a version tag such as `v1.0` runs `.github/workflows/release.yml`.
GitHub Actions runs the tests and lint, builds the release APK, signs it with
`apksigner`, verifies the signature, and publishes the APK and SHA-256 checksum
to GitHub Releases. Before tagging subsequent versions, increment `versionCode`
and update `versionName` in `app/build.gradle.kts`.

The workflow requires repository secrets `APK_KEYSTORE_BASE64` (base64 of the
PKCS#12 keystore with alias `apkextractor`) and `APK_KEYSTORE_PASSWORD` (same
password for store and key). Keep a secure backup outside Git and restrict tag
creation to trusted maintainers. Retain the same key for future updates.
Uninstall any debug build before installing a release with a different signature.

## Use

1. Search by app label or package ID. **Show system** includes preinstalled
   apps and updated system apps. Use refresh after installing or updating apps.
2. Tap **Extract** to review the version, format and estimated input size.
   Export opens the system document picker. Share first writes a verified
   copy into private cache, then opens the system chooser with a temporary
   read grant for that file. Share directories older than one day are eligible
   for cleanup on the next share. Android may evict cache files earlier.
3. Hold a row to enter batch selection, tap other rows, then choose a folder.
   Each export runs sequentially. Review the final count and any individual
   errors. Android restricts which folders can be selected.

For fully local use, select an on-device location. A document provider or
share recipient chosen by the user may have its own networking and retention
policies. Only export applications you have the right to copy.

## Format and integrity

- **Single APK:** streams `ApplicationInfo.sourceDir` unchanged. The SHA-256
  of the original stream must match the reopened destination. No repackaging
  or signing occurs.
- **Split APK:** `_split-backup.zip` contains `base.apk`, indexed entries for
  every installed `splitSourceDirs` component, and UTF-8 `metadata.json`.
  The JSON keys are `packageName`, `versionName`, `versionCode`, `baseApk`
  and `splitApks` (ordered archive entry names). The entire ZIP is checked
  against its SHA-256 after writing. Verification checks transfer integrity,
  not publisher identity.
- A ZIP backup cannot be installed directly. Its APKs require a compatible
  device and a split-aware installer in a single installation session. Installed
  splits can depend on CPU, screen density, language and installed features.
  Other device variants, uninstalled modules, external assets, licenses and
  private app data are outside the backup. If any listed component is
  unavailable, the export fails to prevent an incomplete backup.
- Some providers do not support reopening, truncation or deletion. Failed
  exports attempt cleanup. Check for empty or partial documents after a failure,
  cancellation or forced process termination. Keep the app open during work.
  Jobs survive rotation via the ViewModel; Android can terminate the process,
  and exports do not automatically resume. Cancellation is cooperative between
  I/O calls. Size estimates exclude archive overhead.

## Package visibility and privacy

Android 11+ filters `PackageManager` results. A complete inventory of arbitrary
installed packages, including apps without launcher activities, is central to
the selection and backup workflow. Known package names and launcher intent
queries cannot enumerate that set. The manifest declares `QUERY_ALL_PACKAGES`
and scopes the matching lint exception to that declaration. This permission
does not grant access to other profiles, private data or restricted APK paths.
Android, device management and OEM policies may silently filter results.
The utility does not request root, installer, or broad storage permissions.
There is no analytics SDK, inventory database or upload service.

Google Play treats installed app inventories as personal and sensitive data.
Broad visibility is restricted to eligible core functionality. Before Play
distribution, review the [QUERY_ALL_PACKAGES policy](https://support.google.com/googleplay/android-developer/answer/10158779),
complete the required permissions declaration, provide appropriate privacy
disclosures and obtain approval. Eligibility is not guaranteed. If the use
case is ineligible, remove the permission and limit discovery to specific
[`<queries>` declarations](https://developer.android.com/training/package-visibility/declaring)
with correspondingly reduced coverage.

## Code and verification

`MainActivity` hosts Compose. `ui/` renders lifecycle-aware StateFlow data
from `ExtractorViewModel`. `data/` maps PackageManager records. `export/`
separates stream copying, ZIP generation and batch execution from document
URIs and FileProvider storage. File operations run on the I/O dispatcher.

Debug unit tests build the signed debug APK and round-trip it through the
engine, compare hashes, inspect archive contents and metadata, and cover
mapping, filename safety, provider failure, corruption, missing splits,
cancellation and batch continuation. Reports are in `app/build/reports/`.

For device testing, check both API 30 and API 37. Compare the inventory with
the current profile, exercise search and system visibility, rotate during
export, cancel a large batch, and test sharing to a local receiver. Verify
the exported standalone APK with `apksigner verify` and compare `sha256sum`
against the original where readable. For a split install compare the ZIP
entries with `adb shell pm path PACKAGE` and verify each embedded APK.
