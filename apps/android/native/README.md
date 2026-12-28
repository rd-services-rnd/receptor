# Bundled binaries

Android won't let an app run files it has written itself, so Receptor's command-line tools ship inside the APK as `lib<name>.so` in the native library folder. `build.sh` builds them from source with the Android NDK, against bionic, for arm64-v8a. The binaries target API 33; the apps themselves need Android 14 (API 34) or later.

## What's built

| File | Program | Version | Notes |
|---|---|---|---|
| `libbash.so` | bash | 5.3, patch 20 | Bundled readline and termcap, no curses. |
| `libcurl.so` | curl (the program) | 8.23.0 | OpenSSL 3.5.9 linked in statically. zlib from Android. |
| `libjq.so` | jq | 1.8.2 | Bundled oniguruma, so regex functions work. |
| `libsqlite3.so` | sqlite3 shell | 3.54.0 | FTS5, R*Tree, maths functions, dbstat. |
| `librg.so` | ripgrep | 15.2.0 | With PCRE2 (`rg -P`). |
| `libbusybox.so` | busybox | 1.38.0 | 238 applets, best effort (see below). |

Each one is a stripped, position-independent aarch64 executable that only needs libraries Android already has (`libc.so`, `libm.so`, `libdl.so`, `liblog.so`, `libz.so`). The script checks this and prints a table at the end.

All sources are pinned. Tarballs are checked against a sha256 in the script.

## Running it

```sh
apps/android/native/build.sh                # everything
apps/android/native/build.sh curl jq        # just these
FORCE=1 apps/android/native/build.sh bash   # rebuild even if up to date
```

Output goes to `apps/android/native/out/arm64-v8a/`, downloads and build trees to `apps/android/native/work/` (all git-ignored). Running it again skips anything already built at the same version.

Each run also packs the source of bash and BusyBox into `apps/android/native/sources/receptor-bash-busybox-source.tar.gz`. Their licences ask for it to be offered beside the apps.

The licence texts the apps carry are in `apps/android/shellkit/src/main/assets/licenses/`. The build stops if one no longer matches the source it came from, so copy the new text over when you update a program. `go.txt`, `pcre2.txt` and `rust.txt` aren't checked.

Needs: the NDK at `/opt/android-sdk/ndk/30.0.16248370` (or set `ANDROID_NDK_HOME`), rustup and cargo, plus the usual build tools (jq, make, gcc for host tools, perl, patch, xz, bzip2, unzip).

A clean build takes about 4 minutes on 4 cores, if the crates are already cached in `~/.cargo`; allow a few more minutes the first time.

## Names at runtime

The app links each file into a bin directory under its usual name: `libbash.so` → `bash`, `libcurl.so` → `curl`, `libjq.so` → `jq`, `libsqlite3.so` → `sqlite3`, `librg.so` → `rg`, `libbusybox.so` → `busybox`. Busybox applets are run as `busybox <applet>` (or linked by applet name if wanted); Android's own toybox already covers most of them.

## Environment the app should set

- `PATH`: the bin directory first, then Android's. bash's built-in default is Android's system path (`/system/bin` and friends), so nothing points at `/usr` or a Termux prefix.
- `TMPDIR`: a writable directory, such as the app's cache. bash here-documents, sqlite3 and others need it; otherwise they try `/tmp`, which doesn't exist on Android.
- `HOME`: a writable directory. jq reads `~/.jq`, bash keeps its history there.
- `SSL_CERT_DIR=/apex/com.android.conscrypt/cacerts:/system/etc/security/cacerts`: recommended for Go programs. Go only looks in `/system/etc/security/cacerts` by default, and since Android 14 the up-to-date store lives in the Conscrypt APEX. curl already uses this list by default.
- `TERM=dumb` (or leave it unset) for non-interactive use. Nothing needs `TERMINFO`.

## CA certificates and curl

curl looks in `/apex/com.android.conscrypt/cacerts` and then `/system/etc/security/cacerts` by default, and `SSL_CERT_DIR`, `SSL_CERT_FILE` and `CURL_CA_BUNDLE` override that as usual.

Android names the files in those folders by OpenSSL's old (MD5) subject hash, which OpenSSL 3 doesn't look for. `patches/openssl-android-cacerts-old-hash.patch` makes OpenSSL try the old hash when the current one finds nothing, so the folders work without making a bundle file first.

## curl reads no default config file

`patches/curl-no-default-config.patch` stops curl reading `.curlrc` (from `CURL_HOME`, `XDG_CONFIG_HOME` or `HOME`) unless it is named with `-K`. Without the patch, a `~/.curlrc` written by one script would change every later curl in that agent's sandbox: an extra URL, a proxy, or data posted somewhere else. Setting `CURL_HOME` is not enough, because curl falls through to `HOME` when `CURL_HOME` has no file.

sqlite3 still reads `~/.sqliterc` and jq still loads `~/.jq`.

## Known gaps

- `build.sh` only checks the files themselves: their type, linker and the libraries they need. It doesn't run them, so try your change on a phone.
- curl has no HTTP/2 or HTTP/3 (no nghttp2 or ngtcp2), no IDN and no public suffix list.
- bash has no curses, so interactive line editing falls back to a basic terminal. That's fine for scripts.
- sqlite3 has no line editing.
- busybox is best effort: if it fails, the rest of the build still succeeds and says so. These applets are left out because bionic or an unrooted phone can't support them: hush (ash is the shell), hostid, nslookup, ping, login and password tools, mount and module tools, network configuration, syslog, System V IPC, utmp-based tools and the daemons. Its `wget` has no HTTPS (use curl).
- Python is out of scope.
