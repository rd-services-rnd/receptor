#!/usr/bin/env bash
set -euo pipefail

readonly WORKFLOW=.github/workflows/build.yml
readonly RELAY_PROTOCOL=protocol/relay.json
readonly SANDBOXES_PROTOCOL=protocol/sandboxes.json
readonly SOURCE_ARTIFACT=bash-busybox-source
readonly SOURCE_ARCHIVE=receptor-bash-busybox-source.tar.gz

fail() {
    echo "publish-release: $*" >&2
    exit 1
}

usage() {
    cat >&2 <<'USAGE'
usage: tools/publish-release.sh <version>

Makes a draft release v<version> from the signed files that build.yml left in the
draft release build-<version>. The build has to be one of main's.
It checks that every APK has the release certificate and that version, gives each
one the name the install page links to, and adds the source archive for bash and
BusyBox from the same run, and SHA256SUMS. It publishes nothing: it prints the
command that does.
It reads BUILD_TOOLS (the folder with apksigner and aapt2) and needs gh, signed in
to an account that can change the repository. Run it from the repository root.
USAGE
    exit 2
}

require_tools() {
    local name
    for name in gh jq unzip sha256sum; do
        command -v "$name" > /dev/null || fail "$name is not installed"
    done
    [ -n "${BUILD_TOOLS:-}" ] || fail "BUILD_TOOLS is not set"
    [ -x "$BUILD_TOOLS/aapt2" ] || fail "no aapt2 in $BUILD_TOOLS"
}

get_repository() {
    sed -n 's/^receptor\.repository=//p' apps/android/gradle.properties
}

get_release_certificate() {
    sed -n 's/^ *RELEASE_CERT_SHA256: //p' "$WORKFLOW"
}

get_build_commit() {
    local commit
    commit=$(gh release view "build-$version" --repo "$repository" --json targetCommitish | jq -r .targetCommitish)
    [[ "$commit" =~ ^[0-9a-f]{40}$ ]] || fail "build-$version doesn't name an exact commit"
    echo "$commit"
}

require_no_release() {
    local error
    if error=$(gh release view "v$version" --repo "$repository" 2>&1 > /dev/null); then
        fail "there is already a release v$version"
    fi
    [ "$error" = "release not found" ] || fail "couldn't check for a release v$version: $error"
}

get_main_run() {
    local runs run number
    runs=$(gh run list --repo "$repository" --workflow "$(basename "$WORKFLOW")" --branch main --commit "$commit" --json databaseId,number |
        jq -r '.[] | "\(.databaseId) \(.number)"')
    while read -r run number; do
        if GITHUB_REPOSITORY=$repository GITHUB_RUN_NUMBER=$number tools/build-version.sh | grep -Fxq "version=$version"; then
            echo "$run"
            return
        fi
    done <<< "$runs"
    fail "no build of main made version $version from $commit"
}

list_built_and_published_names() {
    local template slots slot sandbox
    printf '%s %s\n' \
        "receptor-$version.apk" receptor.apk \
        "receptor-connection-$version.apk" receptor-code.apk \
        screen-release.apk receptor-screen.apk \
        pin-release.apk receptor-pin-unlock.apk \
        sms-release.apk receptor-texts.apk
    template=$(jq -er .updates.sandboxApkInput "$RELAY_PROTOCOL")
    slots=$(jq -er '.slots | keys[]' "$SANDBOXES_PROTOCOL")
    while IFS= read -r slot; do
        sandbox=${template//\{slot\}/$slot}
        echo "sandbox-apks/$sandbox $sandbox"
    done <<< "$slots"
}

copy_apks() {
    local names built published
    names=$(list_built_and_published_names)
    while read -r built published; do
        [ -f "$work/built/$built" ] || fail "build-$version has no $built"
        cp "$work/built/$built" "$files/$published"
    done <<< "$names"
}

require_release_version() {
    local apk badging
    for apk in "$files"/*.apk; do
        badging=$("$BUILD_TOOLS/aapt2" dump badging "$apk")
        grep -q "^package: .* versionName='${version//./\\.}'" <<< "$badging" || fail "$(basename "$apk") isn't version $version"
    done
}

download_build() {
    gh release download "build-$version" --repo "$repository" --pattern receptor-apks.zip --dir "$work"
    unzip -q "$work/receptor-apks.zip" -d "$work/built"
}

download_source() {
    gh run download "$run" --repo "$repository" --name "$SOURCE_ARTIFACT" --dir "$work/source" ||
        fail "the build's $SOURCE_ARTIFACT archive is missing or has expired"
    [ -s "$work/source/$SOURCE_ARCHIVE" ] || fail "$SOURCE_ARTIFACT has no $SOURCE_ARCHIVE"
    cp "$work/source/$SOURCE_ARCHIVE" "$files/"
}

build_notes() {
    cat <<NOTES
To install Receptor on Android, follow the steps at https://receptor.sh/install.

\`SHA256SUMS\` lists the checksum of every file here, so you can check your download. \`$SOURCE_ARCHIVE\` is the source code for bash and BusyBox, two open-source tools in the sandbox apps.
NOTES
}

[ $# -eq 1 ] || usage
version=$1
[[ "$version" =~ ^[0-9]{1,4}\.[0-9]{1,4}\.[0-9]{1,10}$ ]] || fail "the version must be three numbers, like 0.3.61"
[ -f "$WORKFLOW" ] || fail "run it from the repository root"
require_tools
repository=$(get_repository)
commit=$(get_build_commit)
require_no_release
run=$(get_main_run)

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
files="$work/files"
mkdir "$files"
download_build
copy_apks
RELEASE_CERT_SHA256=$(get_release_certificate) tools/sign-release.sh --check-only "$files"
require_release_version
download_source
(cd "$files" && sha256sum -- * > "$work/SHA256SUMS")
mv "$work/SHA256SUMS" "$files/"
build_notes > "$work/notes.md"

gh release create "v$version" "$files"/* --repo "$repository" --draft --target "$commit" \
    --title "Receptor $version" --notes-file "$work/notes.md"
echo "publish-release: v$version is a draft. Look at it, then publish it with:"
echo "gh release edit v$version --repo $repository --draft=false --latest"
