#!/usr/bin/env bash
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
WORK="$HERE/work"
OUT="$HERE/out/arm64-v8a"
DL="$WORK/dl"
SRC="$WORK/src"
PREFIX="$WORK/prefix"
STAMPS="$WORK/stamps"
LICENSES="$HERE/../shellkit/src/main/assets/licenses"
SOURCES="$HERE/sources/receptor-bash-busybox-source.tar.gz"

NDK="${ANDROID_NDK_HOME:-/opt/android-sdk/ndk/30.0.16248370}"
API=33
TRIPLE=aarch64-linux-android
JOBS="${JOBS:-$(nproc)}"

TC="$NDK/toolchains/llvm/prebuilt/linux-x86_64"
CC="$TC/bin/${TRIPLE}${API}-clang"
CXX="$TC/bin/${TRIPLE}${API}-clang++"
AR="$TC/bin/llvm-ar"
RANLIB="$TC/bin/llvm-ranlib"
STRIP="$TC/bin/llvm-strip"
READELF="$TC/bin/llvm-readelf"
SYSROOT="$TC/sysroot"

ANDROID_PATH="/product/bin:/apex/com.android.runtime/bin:/apex/com.android.art/bin:/system_ext/bin:/system/bin:/system/xbin:/odm/bin:/vendor/bin:/vendor/xbin"
CA_PATH="/apex/com.android.conscrypt/cacerts:/system/etc/security/cacerts"

ALLOWED_NEEDED="libc.so libm.so libdl.so liblog.so libz.so"

BASH_VER=5.3
BASH_PATCHES=20
BASH_URL="https://ftp.gnu.org/gnu/bash/bash-$BASH_VER.tar.gz"
BASH_SHA=0d5cd86965f869a26cf64f4b71be7b96f90a3ba8b3d74e27e8e9d9d5550f31ba
BASH_PATCH_SHAS=(
  1f608434364af86b9b45c8b0ea3fb3b165fb830d27697e6cdfc7ac17dee3287f
  e385548a00130765ec7938a56fbdca52447ab41fabc95a25f19ade527e282001
  f245d9c7dc3f5a20d84b53d249334747940936f09dc97e1dcb89fc3ab37d60ed
  9591d245045529f32f0812f94180b9d9ce9023f5a765c039b852e5dfc99747d0
  cca1ef52dbbf433bc98e33269b64b2c814028efe2538be1e2c9a377da90bc99d
  29119addefed8eff91ae37fd51822c31780ee30d4a28376e96002706c995ff10
  c0976bbfffa1453c7cfdd62058f206a318568ff2d690f5d4fa048793fa3eb299
  097cd723cbfb8907674ac32214063a3fd85282657ec5b4e544d2c0f719653fb4
  eee30fe78a4b0cb2fe20e010e00308899cfc613e0774ebb3c8557a1552f24f8c
  cf76f1cce2ea300c18bff9f002d21f280cc931acd17c28518110b93fe6e72569
  0298df8f5ea2a31d3be43ed7d269c5b3c7c342dd5b570bea7f64d66dcbbe7531
  d71379b39bebaedaf123414414e77fb458a0a43b9ad3116594c6df7ca6754573
  042f9cda967e24bf4211944697441e93d06ff42b4b998629a98a1b249279f200
  bd4360b401d38507e358783dcad8536a99c6789f0d3a5bd0cfb8c4a34144696c
  55b79ceee2fc27f6767eed697e939a7eb2fe2a28c01556bd75f18d581014f46e
  9ea29b266b7d24cb34d0ff3f1c4631e4d527bfe2d1ef15d17cdb924bf31ef767
  443b927b45c1558ca72052410f8b8f6e5152b617ed707061a2781d4375b0d1c3
  ae715d76c50341d7d7095e9a8d2eeed1ca9546152c2ac7289206f90cf30ac697
  a25c581e4d0057dea3833918438a930e2e86ee4c6dc17fe15267b7f04cbc4e3d
  df217ed3a9122aa2286d9b67bbe348661b6a9db262b580c29150dae55d532896
)

OPENSSL_VER=3.5.9
OPENSSL_URL="https://github.com/openssl/openssl/releases/download/openssl-$OPENSSL_VER/openssl-$OPENSSL_VER.tar.gz"
OPENSSL_SHA=603f5602e2eef00d77fbd429d34dcd5822bb301757a1bc9cdb24c670f1eb859a
OPENSSL_PATCH="$HERE/patches/openssl-android-cacerts-old-hash.patch"
OPENSSL_BUILD_ID="$OPENSSL_VER+$(sha256sum "$OPENSSL_PATCH" | cut -c1-12)"

CURL_VER=8.23.0
CURL_URL="https://curl.se/download/curl-$CURL_VER.tar.xz"
CURL_SHA=8dadd7d2536a314f982ad05a651b713f426bf7d02cc2c76cffb9796f2218e6c5
CURL_PATCH="$HERE/patches/curl-no-default-config.patch"
CURL_BUILD_ID="$CURL_VER+$(sha256sum "$CURL_PATCH" | cut -c1-12)"

JQ_VER=1.8.2
JQ_URL="https://github.com/jqlang/jq/releases/download/jq-$JQ_VER/jq-$JQ_VER.tar.gz"
JQ_SHA=71b8d6e8f5fe81f6c6d0d110e3892251f6ce76ed095abd315e26e6e1193af3af

SQLITE_VER=3.54.0
SQLITE_NUM=3540000
SQLITE_URL="https://www.sqlite.org/2026/sqlite-amalgamation-$SQLITE_NUM.zip"
SQLITE_SHA=68e913b0fe8ec6b4e5f391c594a28872884e80d6cd042a1e50c957be46b5aa4d

RG_VER=15.2.0
RG_URL="https://static.crates.io/crates/ripgrep/ripgrep-$RG_VER.crate"
RG_SHA=a30750b6d0743bfdd2656ebbaf4555aa278c43144b84bc389bcbfa399485ec71

BUSYBOX_VER=1.38.0
BUSYBOX_URL="https://busybox.net/downloads/busybox-$BUSYBOX_VER.tar.bz2"
BUSYBOX_SHA=34f9ea6ff8636f2c9241153b9114eefa9e65674a45318ae1ef95bb5f31c53bb2

RETRY_THROUGH_RELEASE_HOST_OUTAGES=(--retry 12 --retry-delay 30 --retry-all-errors)

ALL_TARGETS="bash curl jq sqlite3 rg busybox"
OPTIONAL_TARGETS="busybox"

source "$HERE/support.sh"

fresh_src() {
  local d="$SRC/$1"
  rm -rf "$d"
  mkdir -p "$d"
  printf '%s' "$d"
}

cross_env() {
  export CC CXX AR RANLIB STRIP
  export CFLAGS="-O2 -fPIC -ffunction-sections -fdata-sections"
  export LDFLAGS="-Wl,--gc-sections -Wl,-z,relro -Wl,-z,now"
  export PKG_CONFIG_PATH="" PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig"
}

install_bin() {
  mkdir -p "$OUT"
  "$STRIP" --strip-all -o "$OUT/lib$2.so.tmp" "$1"
  chmod 0755 "$OUT/lib$2.so.tmp"
  mv "$OUT/lib$2.so.tmp" "$OUT/lib$2.so"
}

stamp_of() { printf '%s/%s' "$STAMPS" "$1"; }
up_to_date() {
  local name=$1 ver=$2
  [[ ${FORCE:-0} != 1 && -f $OUT/lib$name.so && -f $(stamp_of "$name") && $(cat "$(stamp_of "$name")") == "$ver" ]]
}
mark_done() { mkdir -p "$STAMPS"; printf '%s' "$2" > "$(stamp_of "$1")"; }

fetch_bash_patch() {
  local number
  number=$(printf '%03d' "$1")
  fetch "https://ftp.gnu.org/gnu/bash/bash-$BASH_VER-patches/bash${BASH_VER//./}-$number" "${BASH_PATCH_SHAS[$(($1 - 1))]}"
}

build_bash() {
  local ver="$BASH_VER.$BASH_PATCHES"
  up_to_date bash "$ver" && { log "bash $ver up to date"; return; }
  log "building bash $ver"
  local tarball d i
  tarball=$(fetch "$BASH_URL" "$BASH_SHA")
  d=$(fresh_src bash)
  tar -xzf "$tarball" -C "$d" --strip-components=1
  check_license bash "$d/COPYING"
  for ((i = 1; i <= BASH_PATCHES; i++)); do
    patch -d "$d" -p0 -s < "$(fetch_bash_patch "$i")"
  done

  sed -i \
    -e "s|\"/usr/local/bin:/usr/local/sbin:/usr/bin:/usr/sbin:/bin:/sbin:.\"|\"$ANDROID_PATH\"|" \
    -e 's|"/bin:/usr/bin:/sbin:/usr/sbin"|"/system/bin:/system/xbin:/vendor/bin"|' \
    -e 's|"/usr/local/lib/bash:/usr/lib/bash:/opt/local/lib/bash:/usr/pkg/lib/bash:/opt/pkg/lib/bash:."|"."|' \
    "$d/config-top.h"
  grep -q "/system/bin:/system/xbin:/odm" "$d/config-top.h" || die "could not set bash default PATH"

  (
    cd "$d"
    cross_env
    export bash_cv_job_control_missing=present bash_cv_sys_siglist=yes \
      bash_cv_func_sigsetjmp=present bash_cv_unusable_rtsigs=no \
      bash_cv_dev_fd=whacky bash_cv_getcwd_malloc=yes ac_cv_func_mbsnrtowcs=no \
      bash_cv_func_strchrnul_works=yes bash_cv_func_ctype_nonascii=yes \
      bash_cv_wcwidth_broken=no bash_cv_dup2_broken=no bash_cv_pgrp_pipe=no \
      bash_cv_ulimit_maxfds=yes bash_cv_func_snprintf=yes bash_cv_func_vsnprintf=yes \
      bash_cv_printf_a_format=yes bash_cv_type_rlimit=rlim_t
    local host_tools_c_std_before_c23=gnu17
    export CC_FOR_BUILD="${CC_FOR_BUILD:-gcc} -std=$host_tools_c_std_before_c23"
    ./configure --host=$TRIPLE --build="$(./support/config.guess)" \
      --prefix=/ --without-bash-malloc --disable-nls --enable-multibyte \
      --enable-readline --without-curses \
      --enable-alias --enable-history --enable-job-control
    make -j"$JOBS" bash
  )
  install_bin "$d/bash" bash
  check_bin bash
  mark_done bash "$ver"
}

build_openssl() {
  [[ ${FORCE:-0} != 1 && -f $PREFIX/lib/libssl.a && -f $(stamp_of openssl) \
    && $(cat "$(stamp_of openssl)") == "$OPENSSL_BUILD_ID" ]] && return
  log "building OpenSSL $OPENSSL_VER (static)"
  local tarball d
  tarball=$(fetch "$OPENSSL_URL" "$OPENSSL_SHA")
  d=$(fresh_src openssl)
  tar -xzf "$tarball" -C "$d" --strip-components=1
  check_license openssl "$d/LICENSE.txt"
  patch -d "$d" -p1 -s < "$OPENSSL_PATCH"
  rm -rf "$PREFIX"
  (
    cd "$d"
    export ANDROID_NDK_ROOT="$NDK" PATH="$TC/bin:$PATH"
    ./Configure android-arm64 -D__ANDROID_API__=$API \
      --prefix="$PREFIX" --libdir=lib --openssldir=/system/etc/security \
      no-shared no-module no-engine no-tests no-docs no-apps no-ui-console \
      -O2 -fPIC -ffunction-sections -fdata-sections
    make -j"$JOBS" build_libs
    make install_dev
  )
  mark_done openssl "$OPENSSL_BUILD_ID"
}

build_curl() {
  local ver="$CURL_BUILD_ID+openssl-$OPENSSL_BUILD_ID"
  up_to_date curl "$ver" && { log "curl $ver up to date"; return; }
  build_openssl
  log "building curl $CURL_VER"
  local tarball d
  tarball=$(fetch "$CURL_URL" "$CURL_SHA")
  d=$(fresh_src curl)
  tar -xJf "$tarball" -C "$d" --strip-components=1
  check_license curl "$d/COPYING"
  patch -d "$d" -p1 -s -N --fuzz=0 < "$CURL_PATCH"
  if grep -q 'parseconfig(NULL' "$d/src/tool_operate.c"; then die "curl patch did not remove the default config read"; fi
  (
    cd "$d"
    cross_env
    export CPPFLAGS="-I$PREFIX/include" LDFLAGS="$LDFLAGS -L$PREFIX/lib" LIBS="-ldl"
    ./configure --host=$TRIPLE --prefix=/ \
      --disable-shared --enable-static \
      --with-openssl="$PREFIX" --with-zlib="$SYSROOT/usr" \
      --with-ca-path="$CA_PATH" --without-ca-bundle --without-ca-fallback \
      --enable-threaded-resolver --enable-ipv6 \
      --without-libpsl --without-libidn2 --without-nghttp2 --without-nghttp3 \
      --without-ngtcp2 --without-brotli --without-zstd --without-libssh2 \
      --without-librtmp --disable-ldap --disable-ldaps --disable-manual \
      --disable-docs --disable-dependency-tracking
    make -j"$JOBS" -C lib
    make -j"$JOBS" -C src curl
  )
  install_bin "$d/src/curl" curl
  check_bin curl
  mark_done curl "$ver"
}

build_jq() {
  up_to_date jq "$JQ_VER" && { log "jq $JQ_VER up to date"; return; }
  log "building jq $JQ_VER (with bundled oniguruma)"
  local tarball d
  tarball=$(fetch "$JQ_URL" "$JQ_SHA")
  d=$(fresh_src jq)
  tar -xzf "$tarball" -C "$d" --strip-components=1
  check_license jq "$d/COPYING"
  check_license oniguruma "$d/vendor/oniguruma/COPYING"
  (
    cd "$d"
    cross_env
    ./configure --host=$TRIPLE --prefix=/ \
      --with-oniguruma=builtin --disable-shared --enable-static \
      --disable-docs --disable-valgrind \
      --disable-maintainer-mode --disable-dependency-tracking
    make -j"$JOBS"
  )
  install_bin "$d/jq" jq
  check_bin jq
  mark_done jq "$JQ_VER"
}

build_sqlite3() {
  up_to_date sqlite3 "$SQLITE_VER" && { log "sqlite3 $SQLITE_VER up to date"; return; }
  log "building sqlite3 $SQLITE_VER"
  local zip d
  zip=$(fetch "$SQLITE_URL" "$SQLITE_SHA")
  d=$(fresh_src sqlite3)
  unzip -q "$zip" -d "$d"
  d="$d/sqlite-amalgamation-$SQLITE_NUM"
  "$CC" -O2 -ffunction-sections -fdata-sections \
    -DSQLITE_THREADSAFE=1 -DSQLITE_DQS=0 \
    -DSQLITE_ENABLE_FTS5 -DSQLITE_ENABLE_RTREE -DSQLITE_ENABLE_GEOPOLY \
    -DSQLITE_ENABLE_MATH_FUNCTIONS -DSQLITE_ENABLE_DBSTAT_VTAB \
    -DSQLITE_ENABLE_BYTECODE_VTAB -DSQLITE_ENABLE_STMTVTAB \
    -DSQLITE_ENABLE_COLUMN_METADATA -DSQLITE_ENABLE_PERCENTILE \
    -DHAVE_USLEEP=1 -DHAVE_LOCALTIME_R=1 -DHAVE_GMTIME_R=1 \
    -o "$d/sqlite3" "$d/shell.c" "$d/sqlite3.c" \
    -Wl,--gc-sections -Wl,-z,relro -Wl,-z,now -ldl -lm
  install_bin "$d/sqlite3" sqlite3
  check_bin sqlite3
  mark_done sqlite3 "$SQLITE_VER"
}

build_rg() {
  up_to_date rg "$RG_VER" && { log "ripgrep $RG_VER up to date"; return; }
  log "building ripgrep $RG_VER"
  local crate d
  crate=$(fetch "$RG_URL" "$RG_SHA")
  d=$(fresh_src rg)
  tar -xzf "$crate" -C "$d" --strip-components=1
  rustup target list --installed | grep -qx aarch64-linux-android \
    || rustup target add aarch64-linux-android
  (
    cd "$d"
    export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$CC"
    export CC_aarch64_linux_android="$CC" AR_aarch64_linux_android="$AR"
    export CARGO_TARGET_DIR="$d/target"
    export CARGO_PROFILE_RELEASE_STRIP=true
    cargo build --release --locked --target aarch64-linux-android --features pcre2
  )
  list_ripgrep_licenses "$d" > "$d/licenses.txt"
  check_license ripgrep "$d/licenses.txt"
  install_bin "$d/target/aarch64-linux-android/release/rg" rg
  check_bin rg
  mark_done rg "$RG_VER"
}

build_busybox() {
  up_to_date busybox "$BUSYBOX_VER" && { log "busybox $BUSYBOX_VER up to date"; return; }
  log "building busybox $BUSYBOX_VER (best effort)"
  local tarball d
  tarball=$(fetch "$BUSYBOX_URL" "$BUSYBOX_SHA")
  d=$(fresh_src busybox)
  tar -xjf "$tarball" -C "$d" --strip-components=1
  check_license busybox "$d/LICENSE"
  (
    cd "$d"
    local mk=(ARCH=arm64 CC="$CC" HOSTCC=gcc AR="$AR" STRIP="$STRIP"
      NM="$TC/bin/llvm-nm" OBJCOPY="$TC/bin/llvm-objcopy" OBJDUMP="$TC/bin/llvm-objdump")
    make "${mk[@]}" defconfig >/dev/null
    busybox_config .config
    (yes '' || true) | make "${mk[@]}" oldconfig >/dev/null
    make "${mk[@]}" -j"$JOBS" busybox
  )
  install_bin "$d/busybox" busybox
  check_bin busybox
  mark_done busybox "$BUSYBOX_VER"
}

busybox_config() {
  local cfg=$1 opt
  local off=(
    STATIC PIE SELINUX FEATURE_HAVE_RPC FEATURE_MOUNT_NFS FEATURE_INETD_RPC
    FEATURE_UTMP FEATURE_WTMP FEATURE_SHADOWPASSWDS USE_BB_PWD_GRP USE_BB_SHADOW
    USE_BB_CRYPT USE_BB_CRYPT_SHA
    ADDGROUP ADDUSER DELGROUP DELUSER GETTY LOGIN PASSWD SU SULOGIN VLOCK CRYPTPW
    MKPASSWD CHPASSWD ADD_SHELL REMOVE_SHELL
    IPCRM IPCS LOGGER SYSLOGD KLOGD LOGREAD FEATURE_IPC_SYSLOG
    HWCLOCK SWAPON SWAPOFF MOUNT UMOUNT NSENTER UNSHARE
    INSMOD RMMOD LSMOD MODPROBE DEPMOD MODINFO
    ARP ARPING ETHER_WAKE IFCONFIG IFENSLAVE IFPLUGD IP IPADDR IPLINK IPROUTE
    IPTUNNEL IPRULE IPNEIGH NAMEIF ROUTE SLATTACH TUNCTL ZCIP BRCTL VCONFIG
    UDHCPC UDHCPD UDHCPC6 DHCPRELAY DUMPLEASES FEATURE_IFUPDOWN_IP IFUP IFDOWN
    NTPD INETD TELNETD FTPD HTTPD TFTPD NC_SERVER SSL_CLIENT
    CONSPY OPENVT CHVT DEALLOCVT SETCONSOLE SETKEYCODES LOADFONT SETFONT
    LOADKMAP DUMPKMAP SHOWKEY KBD_MODE FGCONSOLE
    LAST RUNLEVEL WHO USERS W UPTIME FEATURE_UPTIME_UTMP_SUPPORT
    MESG WALL ADJTIMEX RDATE STTY_DUMMY
    BEEP CHAT FBSET FBSPLASH FLASHCP FLASH_ERASEALL FLASH_LOCK FLASH_UNLOCK
    UBIATTACH UBIDETACH UBIMKVOL UBIRMVOL UBIRSVOL UBIUPDATEVOL UBIRENAME
    MKFS_EXT2 MKFS_VFAT MKFS_MINIX MKFS_REISER MKE2FS MKDOSFS MKSWAP FSCK_MINIX
    FDISK FDFORMAT FREERAMDISK LOSETUP PIVOT_ROOT SWITCH_ROOT CHROOT
    RDEV READAHEAD SETARCH LINUX32 LINUX64 I2CGET I2CSET I2CDUMP I2CDETECT I2CTRANSFER
    LPD LPR LPQ SENDMAIL POPMAILDIR REFORMIME MAKEMIME
    SEEDRNG EJECT CRONTAB CROND
    UEVENT MDEV ACPID BOOTCHARTD HALT POWEROFF REBOOT INIT LINUXRC
    RUNSV RUNSVDIR SV SVC SVOK SVLOGD CHPST SETUIDGID ENVUIDGID ENVDIR SOFTLIMIT
    START_STOP_DAEMON RUN_PARTS
    TC TRACEROUTE TRACEROUTE6 PING PING6 FEATURE_FANCY_PING
    LSATTR CHATTR FSCK TUNE2FS
    VI_REGEX_SEARCH HOSTID HUSH SHELL_HUSH NSLOOKUP FEATURE_NSLOOKUP_BIG
  )
  for opt in "${off[@]}"; do
    sed -i -e "s/^CONFIG_${opt}=.*/# CONFIG_${opt} is not set/" "$cfg"
  done
  sed -i -e 's/^CONFIG_EXTRA_CFLAGS=.*/CONFIG_EXTRA_CFLAGS="-O2 -Wno-unused-command-line-argument -Wno-ignored-optimization-argument"/' \
    -e 's/^CONFIG_EXTRA_LDLIBS=.*/CONFIG_EXTRA_LDLIBS="m"/' "$cfg"
}

list_ripgrep_licenses() (
  cd "$1"
  cargo metadata --format-version 1 --locked --filter-platform aarch64-linux-android --features pcre2 \
    | jq -r '.packages[] | "\(.name) v\(.version)\t\(.manifest_path | rtrimstr("/Cargo.toml"))"' > crate-folders.tsv
  cargo tree --locked --target aarch64-linux-android --features pcre2 -e normal,no-proc-macro --prefix none --format '{p}' \
    | sed 's/ (.*//' | LC_ALL=C sort -u > linked-crates.txt
  local crate folder file
  while read -r crate; do
    folder=$(awk -F'\t' -v crate="$crate" '$1 == crate { print $2 }' crate-folders.tsv)
    printf '==== %s\n\n' "$crate"
    for file in COPYRIGHT LICENSE LICENSE-MIT LICENSE-WHATWG; do
      [[ ! -f $folder/$file ]] || { cat "$folder/$file"; echo; }
    done
  done < linked-crates.txt
)

pack_sources() {
  local staging="$WORK/sources" native licenses i
  native="$staging/apps/android/native"
  licenses="$staging/apps/android/shellkit/src/main/assets/licenses"
  rm -rf "$staging"
  mkdir -p "$native/work/dl" "$(dirname "$licenses")" "$(dirname "$SOURCES")"
  cp "$(fetch "$BASH_URL" "$BASH_SHA")" "$(fetch "$BUSYBOX_URL" "$BUSYBOX_SHA")" "$native/work/dl/"
  for ((i = 1; i <= BASH_PATCHES; i++)); do
    cp "$(fetch_bash_patch "$i")" "$native/work/dl/"
  done
  cp -r "$HERE/build.sh" "$HERE/support.sh" "$HERE/README.md" "$HERE/patches" "$native/"
  cp -r "$LICENSES" "$licenses"
  tar -C "$staging" --sort=name --owner=0 --group=0 --numeric-owner --mtime=@0 -cf - apps | gzip -n > "$SOURCES"
}

build_in_own_process_so_errexit_holds() { "$HERE/build.sh" --one "$1"; }

main() {
  if [[ ${1:-} == --one ]]; then
    "build_$2"
    exit 0
  fi

  [[ -x $CC ]] || die "NDK clang not found at $CC (set ANDROID_NDK_HOME)"
  local targets=("$@") t failed=() start=$SECONDS
  ((${#targets[@]})) || read -ra targets <<<"$ALL_TARGETS"
  for t in "${targets[@]}"; do
    [[ " $ALL_TARGETS " == *" $t "* ]] || die "unknown target: $t (known: $ALL_TARGETS)"
  done
  mkdir -p "$DL" "$SRC" "$PREFIX" "$OUT" "$STAMPS"

  for t in "${targets[@]}"; do
    if [[ " $OPTIONAL_TARGETS " == *" $t "* ]]; then
      if ! build_in_own_process_so_errexit_holds "$t" > "$WORK/$t.log" 2>&1; then
        warn "$t failed (optional, skipped); see $WORK/$t.log"
        failed+=("$t")
      else
        log "$t ok (log: $WORK/$t.log)"
      fi
    else
      build_in_own_process_so_errexit_holds "$t"
    fi
  done

  pack_sources

  for t in "${targets[@]}"; do
    [[ -f $OUT/lib$t.so ]] && check_bin "$t"
  done
  summary
  printf '\nDone in %dm%02ds.' $(((SECONDS - start) / 60)) $(((SECONDS - start) % 60))
  ((${#failed[@]})) && printf ' Skipped: %s.' "${failed[*]}"
  printf '\n'
}

main "$@"
