# Install or update Receptor on Android

This page is for installing Receptor from APK files, the files Android apps are installed from. For an iPhone, follow the [iPhone guide](https://docs.receptor.sh/iphone).

If you'd rather not use our files, you can [build Receptor yourself](building.md).

Android asks you to allow installs from your browser or file manager the first time you open an APK. If [Google Play Protect](https://support.google.com/googleplay/answer/2812853) says it hasn't seen this app before, tap **Scan app** and wait for the result. If it blocks one, stop there and don't work around it.

## Install Receptor

1. Download Receptor from [receptor.sh/install](https://receptor.sh/install), open the file and tap **Install**.
2. Open Receptor, tap **Get started** and follow the steps.
3. [Connect your AI app](https://docs.receptor.sh/connect#connect).

That's all most people need. The optional apps below add more.

## Check that an APK is ours

You don't have to do this, but it's quick if you got the file from someone else. [`apksigner`](https://developer.android.com/tools/apksigner) comes with the Android SDK's build tools:

```sh
apksigner verify --print-certs <file>.apk
```

The SHA-256 certificate digest should be:

```text
dd92e85c4b21bce08f3e1e14e3c321e83c18220a2649277afa05bba7d195b3a8
```

If it's different, we didn't sign that file. An APK you built yourself will show your own key instead.

Each [release on GitHub](https://github.com/rd-services-rnd/receptor/releases) also has a `SHA256SUMS` file with the checksum of every download.

## Add optional apps

Each one adds an ability. Install only what you need, from the same page and the same version as Receptor.

| App | What it adds |
| --- | --- |
| Screen | See the screen, tap and type |
| PIN Unlock | Enter a PIN you've saved. Needs Screen. |
| Texts | Read and send text messages |
| Places | Notice arrivals and departures, and keep location history ([source only](building.md#android), and only with a Receptor you built yourself) |
| Receptor Code and eight sandbox apps | Run scripts |

Then open **Settings → Modules** in Receptor, open each app you installed and approve it with your fingerprint. For Screen, also turn on **Receptor Screen** in Android's Accessibility settings.

If Android says a setting is restricted, open **App info** for that app, tap the three dots and choose **Allow restricted settings**.

### Why there are eight sandbox apps

A sandbox is a separate app where one AI runs its scripts, so it can't reach your data or another AI's files. Android can only keep scripts apart if they run in different apps. The four offline ones can't use the internet directly, and the four online ones can. Receptor Code needs all eight.

## Update

Wait for anything that's running to finish, open the newer APK and tap **Update**. Your settings and connections stay.

Don't uninstall an app to fix a failed update, because that deletes its data.

## Install with adb

If you use [adb](https://developer.android.com/tools/adb), run this for each file:

```sh
adb install -r <file>.apk
```

## Remove a sandbox

In Receptor, check which AI uses it, then tap it under **Settings → Modules** and choose **Uninstall** in Android's App info. Its files are deleted with it.
