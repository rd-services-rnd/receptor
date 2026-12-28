#!/bin/bash
set -euo pipefail
umask 077
cd "$(dirname "$0")"
version=${CI_VERSION:?Set CI_VERSION}
build=${CI_BUILD_NUMBER:-${GITHUB_RUN_NUMBER:-}}
[[ "$version" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ && "$build" =~ ^[1-9][0-9]*$ ]] || exit 64
case "${1:-}" in
    check) signing=(CODE_SIGNING_ALLOWED=NO) ;;
    upload)
        : "${ASC_KEY_ID:?}" "${ASC_ISSUER_ID:?}" "${ASC_KEY_PATH:?}" "${DEVELOPMENT_TEAM:?}"
        [[ "$ASC_KEY_PATH" = /* && -r "$ASC_KEY_PATH" ]] || exit 66
        auth=(-allowProvisioningUpdates -authenticationKeyPath "$ASC_KEY_PATH" -authenticationKeyID "$ASC_KEY_ID" -authenticationKeyIssuerID "$ASC_ISSUER_ID")
        signing=("DEVELOPMENT_TEAM=$DEVELOPMENT_TEAM" "${auth[@]}")
        ;;
    *) exit 64 ;;
esac
xcodegen generate --quiet
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
archive="$work/Receptor.xcarchive"
xcodebuild -project Receptor.xcodeproj -scheme "Receptor Paid" -configuration AppStore \
    -destination "generic/platform=iOS" -archivePath "$archive" \
    "MARKETING_VERSION=$version" "CURRENT_PROJECT_VERSION=$build" "${signing[@]}" archive
app="$archive/Products/Applications/Receptor.app"
for bundle in "$app" "$app/PlugIns/ReceptorWidgets.appex"; do
    [[ $(plutil -extract CFBundleShortVersionString raw "$bundle/Info.plist") == "$version" ]]
    [[ $(plutil -extract CFBundleVersion raw "$bundle/Info.plist") == "$build" ]]
    plutil -lint "$bundle/PrivacyInfo.xcprivacy"
done
[[ $(plutil -extract ITSAppUsesNonExemptEncryption raw "$app/Info.plist") == false ]]
if [[ "$1" == upload ]]; then
    xcodebuild -exportArchive -archivePath "$archive" -exportPath "$work/export" \
        -exportOptionsPlist UploadOptions.plist "${auth[@]}"
fi
