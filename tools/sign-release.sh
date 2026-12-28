#!/usr/bin/env bash
set -euo pipefail

fail() {
    echo "sign-release: $*" >&2
    exit 1
}

usage() {
    cat >&2 <<'EOF'
usage: tools/sign-release.sh <directory>
       tools/sign-release.sh --check-only <directory>

Signs every APK and app bundle in the directory with the release key, in place of
the key each one was built with, then checks that each carries that key.
It reads RECEPTOR_KEYSTORE (the keystore's path), RECEPTOR_KEYSTORE_PASSWORD,
RECEPTOR_KEY_ALIAS, RELEASE_CERT_SHA256 and BUILD_TOOLS (the folder with apksigner).

--check-only signs nothing and changes no file. It only checks the key, and reads
just RELEASE_CERT_SHA256 and BUILD_TOOLS.
EOF
    exit 2
}

require_settings() {
    local name
    for name in "$@"; do
        [ -n "${!name:-}" ] || fail "$name is not set"
    done
}

require_keystore() {
    [ -s "$RECEPTOR_KEYSTORE" ] || fail "the keystore is empty or missing"
}

require_tools() {
    local name
    [ -z "${JAVA_HOME:-}" ] || PATH="$JAVA_HOME/bin:$PATH"
    for name in unzip jarsigner keytool; do
        command -v "$name" > /dev/null || fail "$name is not installed"
    done
}

sign_apk() {
    "$BUILD_TOOLS/apksigner" sign --v2-signing-enabled true --v3-signing-enabled false --v4-signing-enabled false --ks "$RECEPTOR_KEYSTORE" --ks-key-alias "$RECEPTOR_KEY_ALIAS" \
        --ks-pass env:RECEPTOR_KEYSTORE_PASSWORD --key-pass env:RECEPTOR_KEYSTORE_PASSWORD "$1"
}

find_bundle_signature_name() {
    local entries
    entries=$(unzip -Z1 "$1")
    sed -n 's|^META-INF/\([^/]*\)\.SF$|\1|p' <<< "$entries"
}

sign_bundle() {
    local name
    name=$(find_bundle_signature_name "$1")
    jarsigner -keystore "$RECEPTOR_KEYSTORE" -storepass:env RECEPTOR_KEYSTORE_PASSWORD -keypass:env RECEPTOR_KEYSTORE_PASSWORD \
        -sigfile "${name:-RELEASE}" -sigalg SHA256withRSA -digestalg SHA-256 "$1" "$RECEPTOR_KEY_ALIAS" > /dev/null
}

list_apk_certificates() {
    "$BUILD_TOOLS/apksigner" verify --print-certs "$1" | awk '/certificate SHA-256 digest:/ {print $NF}'
}

list_bundle_certificates() {
    jarsigner -verify -strict "$1" > /dev/null 2>&1 || [ $? -eq 4 ] || fail "$1 has a broken signature"
    keytool -printcert -jarfile "$1" | awk '/SHA256:/ {gsub(":", "", $2); print tolower($2)}'
}

require_release_certificate() {
    local file=$1 actual=$2
    [ "$actual" = "$RELEASE_CERT_SHA256" ] || fail "$file has an unexpected signing certificate"
}

check_only=false
if [ "${1:-}" = --check-only ]; then
    check_only=true
    shift
fi
[ $# -eq 1 ] && [ -d "$1" ] || usage
require_settings RELEASE_CERT_SHA256 BUILD_TOOLS
if ! $check_only; then
    require_settings RECEPTOR_KEYSTORE RECEPTOR_KEYSTORE_PASSWORD RECEPTOR_KEY_ALIAS
    require_keystore
fi
require_tools
files=0
while IFS= read -r -d '' file; do
    case "$file" in
        *.apk) $check_only || sign_apk "$file"; require_release_certificate "$file" "$(list_apk_certificates "$file")" ;;
        *.aab) $check_only || sign_bundle "$file"; require_release_certificate "$file" "$(list_bundle_certificates "$file")" ;;
    esac
    files=$((files + 1))
done < <(find "$1" -type f \( -name '*.apk' -o -name '*.aab' \) -print0)
[ "$files" -gt 0 ] || fail "no APKs or app bundles in $1"
if $check_only; then
    echo "sign-release: checked $files files"
else
    echo "sign-release: signed $files files"
fi
