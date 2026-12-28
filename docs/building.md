# Building Receptor

You only need the tools for the part you're working on. Run every command from the main folder of the repository unless it says otherwise.

If you haven't used a command line before, MDN's [crash course](https://developer.mozilla.org/en-US/docs/Learn_web_development/Getting_started/Environment_setup/Command_line) covers enough to follow this page.

| Part | What you need |
| --- | --- |
| Android rules and server code | [JDK 21](https://adoptium.net/temurin/releases/?version=21) |
| Android apps | JDK 21, [Go](https://go.dev/dl/) 1.24 or later (it downloads the exact version we use), and the Android SDK, which comes with [Android Studio](https://developer.android.com/studio) |
| Programs bundled for scripts | Linux, NDK 30.0.16248370 (from Android Studio's SDK Manager), [Rust](https://rustup.rs), and make, gcc, perl, patch, xz, bzip2 and unzip |
| iPhone app | A Mac with Xcode 27.2 or later, and [XcodeGen](https://github.com/yonaskolb/XcodeGen) |
| Relay | [Node.js](https://nodejs.org) 22 |
| Website | Node.js 22 and [Python](https://www.python.org/downloads/) 3 |

## Android

Each app's `AGENTS.md` lists its own tests. These ones don't need the Android SDK:

```sh
cd apps/android
./gradlew :core:test :shell:test :server:test
```

To build the apps, first tell Gradle where the SDK is. Android Studio does this when it opens `apps/android`. Otherwise create `apps/android/local.properties` with one line, using your own path:

```properties
sdk.dir=/home/you/Android/Sdk
```

Then build and install the main app on a phone that's connected with [adb](https://developer.android.com/tools/adb):

```sh
cd apps/android
./gradlew :broker:assembleDebug
adb install -r broker/build/outputs/apk/debug/broker-debug.apk
```

Open Receptor on the phone and follow its setup. The [Android guide](https://docs.receptor.sh/connect) shows how to connect an AI app. To avoid our server, see [connecting directly](direct-access.md) or [running your own](self-hosted-relay.md).

The main app works by itself. The optional apps are separate builds. Tell the script where your copy of the NDK is, then build them from `apps/android` too:

```sh
export ANDROID_NDK_HOME="$HOME/Android/Sdk/ndk/30.0.16248370"
./gradlew :modules:screen:assembleDebug :modules:pin:assembleDebug :modules:sms:assembleDebug :modules:places:assembleDebug
native/build.sh
./gradlew :runtime:assembleDebug :sandbox:assembleDebug
```

`native/build.sh` builds bash, curl and the other programs that scripts use. It takes about five minutes the first time. You can skip it, and scripts will use the simpler shell that comes with Android.

Places works only if you've built Receptor too, with the same key.

Install the ones you want with `adb install -r`. Gradle puts each APK under `build/outputs/apk/` in that app's folder. Then approve them in Receptor under **Settings → Modules**.

For an emulator on an Intel or AMD computer, add `-Preceptor.abi=x86_64`. The bundled programs are only built for arm64 phones.

### Signing

Android only installs an update that's signed with the same key as the app already on the phone, and Receptor's apps only talk to each other if their keys match. Debug builds from one computer share a key, so this just works while you're developing. You can't install your own build over an official one, or mix the two.

For release builds, make a key once. Run this in a folder outside the repository and keep the file safe:

```sh
keytool -genkeypair -v -keystore receptor.jks -alias receptor -keyalg RSA -keysize 4096 -validity 10000
```

Set `RECEPTOR_KEYSTORE` to the file's path, and `RECEPTOR_KEYSTORE_PASSWORD` and `RECEPTOR_KEY_ALIAS` to match, before you run `assembleRelease`.

### If you publish a fork

[Name and logo](../TRADEMARK.md) asks you to give a published fork its own name and icon. On Android, the names are the `android:label` in each app's manifest, or the string it points to, and the icons are `ic_launcher` and `ic_module`. On iPhone, the name is in `apps/ios/project.yml` and the icon is `AppIcon` in `apps/ios/ReceptorApple/Assets.xcassets`.

Then decide about the app ID, which for the main app is `app.receptor.broker`. The apps check each other's IDs, so keeping them is the least work. Your fork then can't be on the same phone as the official Receptor. If you change the IDs, change them everywhere the apps check them, and give the permissions in the manifests new names too. A module made for the official app needs its developer to add your ID and certificate either way.

To have GitHub sign your builds of `main`, make a `release-signing` environment with three secrets: `RECEPTOR_KEYSTORE_B64` (the key file, base64 encoded), `RECEPTOR_KEYSTORE_PASSWORD` and `RECEPTOR_KEY_ALIAS`. In `.github/workflows/build.yml`, also change `RELEASE_CERT_SHA256` to the SHA-256 digest of your own certificate. Until you do both, the `sign` job fails and the other checks still run. The signed files go into a draft release, which only people who can change your repository can see.

### Publish a release

This is for maintainers. The [install page](https://receptor.sh/install) downloads the apps from the latest release on GitHub.

Each build of `main` leaves its signed files in a draft release called `build-<version>`. Test those files on a phone first. Then set `BUILD_TOOLS` to your Android SDK's `build-tools/37.0.0` folder, sign in to `gh`, and run:

```sh
tools/publish-release.sh <version>
```

It checks that every APK has our certificate and the right version, gives each one the name the install page uses, and makes a draft release called `v<version>`. The draft also has the source code for bash and BusyBox, and `SHA256SUMS`. GitHub keeps the source code with the build for 14 days, so run the script before then.

Only maintainers can see the draft. Look through it, then run the command the script printed to publish it. The install page offers the new version straight away.

## iPhone

The rules and shared definitions build and test on a Mac or on Linux with Swift 6.4 or later:

```sh
cd apps/ios
swift test
```

The app itself needs a Mac:

```sh
cd apps/ios
xcodegen generate
open Receptor.xcodeproj
```

Choose the Receptor scheme and an iPhone simulator, then run it. To use a real iPhone with a free Apple account, create `apps/ios/DeviceTeam.xcconfig` with the line `DEVELOPMENT_TEAM = YOURTEAMID` and choose the Receptor Device scheme. That build can't receive push notifications, so the phone only answers while Receptor is open. It connects through our server, because an iPhone can't use your own yet. The [iPhone guide](https://docs.receptor.sh/iphone) shows how to connect an AI app.

## Relay

```sh
cd services/relay
npm ci
npm run typecheck
npm test
```

[Run your own Receptor server](self-hosted-relay.md) shows how to put it online.

## The `receptor` command

```sh
cd apps/android/cli
go vet ./... && go test ./...
```

## Website

```sh
site/build.sh
```

This writes the pages to `site/dist`. The [website guide](../site/AGENTS.md) explains how to test them.

## Convention tests

These check the whole repository for the rules in [AGENTS.md](../AGENTS.md), such as how parts may depend on each other, file length and comments. They only need a JDK, and they run on every pull request.

```sh
apps/android/gradlew -p conventions test
```
