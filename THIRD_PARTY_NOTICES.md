# Other people's work in Receptor

Receptor's own code is under the [MIT licence](LICENSE). It's built on these open-source projects, and each of them keeps its own licence.

## Programs inside the Android sandbox apps

The sandbox apps include these programs, each as a separate file. [`apps/android/native/build.sh`](apps/android/native/build.sh) downloads the original source code, checks it, applies the changes in [`apps/android/native/patches`](apps/android/native/patches) and builds it. It also packs the matching source of bash and BusyBox, with that script and the changes, into `receptor-bash-busybox-source.tar.gz`, as their licences require. That file is beside the apps on each [Android release](https://github.com/rd-services-rnd/receptor/releases).

Each sandbox app carries the licence texts in its `assets/licenses` folder, copied from [`apps/android/shellkit/src/main/assets/licenses`](apps/android/shellkit/src/main/assets/licenses).

| Program | Version | Licence | Source |
| --- | --- | --- | --- |
| bash | 5.3, patch 20 | GPL 3.0 or later | [gnu.org](https://ftp.gnu.org/gnu/bash/) |
| BusyBox | 1.38.0 | GPL 2.0 | [busybox.net](https://busybox.net/downloads/) |
| curl | 8.23.0 | curl licence | [curl.se](https://curl.se/download/) |
| OpenSSL, part of curl | 3.5.9 | Apache 2.0 | [openssl.org](https://github.com/openssl/openssl/releases) |
| jq | 1.8.2 | MIT | [jqlang/jq](https://github.com/jqlang/jq/releases) |
| Oniguruma, part of jq | with jq | BSD 2-Clause | [kkos/oniguruma](https://github.com/kkos/oniguruma) |
| SQLite | 3.54.0 | Public domain | [sqlite.org](https://www.sqlite.org/download.html) |
| ripgrep | 15.2.0 | MIT or Unlicense | [BurntSushi/ripgrep](https://github.com/BurntSushi/ripgrep) |
| Rust libraries, part of ripgrep | with ripgrep | MIT, some also BSD 3-Clause | Listed in [`ripgrep.txt`](apps/android/shellkit/src/main/assets/licenses/ripgrep.txt) |
| PCRE2, part of ripgrep | with ripgrep | BSD 3-Clause | [PCRE2Project/pcre2](https://github.com/PCRE2Project/pcre2) |
| Go's standard library, part of `receptor` | 1.26.11 | BSD 3-Clause | [go.dev](https://go.dev/dl/) |

bash and BusyBox run as separate programs, so their licences cover those two programs and not the rest of Receptor.

## Files in this repository

These are under Apache 2.0. The full text is in [`licenses/Apache-2.0.txt`](licenses/Apache-2.0.txt).

| Files | From |
| --- | --- |
| The icons in `apps/android` that name Material Symbols at the top | [Material Symbols](https://github.com/google/material-design-icons), by Google |
| `gradlew`, `gradlew.bat` and `gradle-wrapper.jar` in `apps/android` | [Gradle](https://github.com/gradle/gradle) |
| `openssl-android-cacerts-old-hash.patch` in `apps/android/native/patches` | A change to [OpenSSL](https://github.com/openssl/openssl) |

`curl-no-default-config.patch`, in the same folder, changes curl and is under the [curl licence](https://curl.se/docs/copyright.html).

`apps/android/broker/src/main/assets/photo-subjects-mlkit.txt` contains the 430 subject names from Google's [ML Kit image labelling label map](https://developers.google.com/ml-kit/vision/image-labeling/label-map), sorted alphabetically. The list is under the [Creative Commons Attribution 4.0 License](https://creativecommons.org/licenses/by/4.0/).

## Libraries

| Used in | Library | Licence |
| --- | --- | --- |
| Android | AndroidX, Jetpack Compose, CameraX and Health Connect | Apache 2.0 |
| Android | Kotlin, kotlinx.coroutines, kotlinx.serialization and Ktor | Apache 2.0 |
| Tests of the iPhone code on Linux | swift-crypto and swift-asn1, neither of them in the app | Apache 2.0 |
| Relay | oauth4webapi and Preact | MIT |

The exact versions are in [`libs.versions.toml`](apps/android/gradle/libs.versions.toml), [`Package.resolved`](apps/ios/Package.resolved) and [`package-lock.json`](services/relay/package-lock.json).

## Libraries under Google's terms

Optional photo search on Android uses Google ML Kit for image labelling (`com.google.android.gms:play-services-mlkit-image-labeling`) and text recognition (`com.google.android.gms:play-services-mlkit-text-recognition`). Google Play services downloads each model on demand. These proprietary libraries are covered by the [ML Kit Terms of Service](https://developers.google.com/ml-kit/terms). They are not open source.
