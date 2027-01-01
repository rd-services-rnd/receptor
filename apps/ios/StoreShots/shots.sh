#!/bin/bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
ios=$(dirname "$here")
work=${STORE_SHOTS_WORK:-$ios/.build/store-shots}
output=${STORE_SHOTS_OUTPUT:-$work/pictures}
app_id=app.receptor.ios
runtime=com.apple.CoreSimulator.SimRuntime.iOS-27-2
min_free_gb=15
max_history_minutes=180
build_jobs=4
umask 077
export PYTHONDONTWRITEBYTECODE=1

find_type() {
    case "$1" in
        iphone) echo com.apple.CoreSimulator.SimDeviceType.iPhone-17 ;;
        ipad-13) echo com.apple.CoreSimulator.SimDeviceType.iPad-Pro-13-inch-M5-12GB ;;
        *) echo "Name iphone or ipad-13" >&2; return 64 ;;
    esac
}

find_size() {
    case "$1" in
        iphone) echo 1206x2622 ;;
        ipad-13) echo 2064x2752 ;;
    esac
}

find_entry_counts() {
    case "$1" in
        iphone) echo 1 6 ;;
        ipad-13) echo 14 14 ;;
    esac
}

get_udid() {
    cat "$work/$1.udid"
}

boot() {
    xcrun simctl boot "$1" 2>/dev/null || true
    xcrun simctl bootstatus "$1" -b >/dev/null
}

create() {
    local udid
    rm -f "$work/$1.seeded"
    if [[ -s "$work/$1.udid" ]]; then
        xcrun simctl shutdown "$(get_udid "$1")" 2>/dev/null || true
        xcrun simctl erase "$(get_udid "$1")"
    else
        xcrun simctl create "store-shots-$1" "$(find_type "$1")" "$runtime" >"$work/$1.udid"
    fi
    udid=$(get_udid "$1")
    boot "$udid"
    xcrun simctl spawn "$udid" defaults write -g AppleLocale en_GB
    xcrun simctl spawn "$udid" defaults write -g AppleLanguages -array en-GB
    [[ "$1" == iphone ]] || run_tests "$1" FullScreenAppsTests
    xcrun simctl shutdown "$udid"
    boot "$udid"
    xcrun simctl install "$udid" "$work/derived-shots/Build/Products/Debug-iphonesimulator/HealthSeeder.app"
    TEST_RUNNER_SHOTS_ZONE=$(build_zone) run_tests "$1" HealthStageTests/testSeedTheHistory
    touch "$work/$1.seeded"
}

has_fresh_history() {
    [[ -n $(find "$work/$1.seeded" -mmin "-$max_history_minutes" 2>/dev/null) ]]
}

run_tests() {
    local device=$1 only=$2 log
    log="$work/$device-${only//\//-}.log"
    (cd "$here" && xcodebuild test-without-building -project StoreShots.xcodeproj -scheme StoreShots \
        -destination "platform=iOS Simulator,id=$(get_udid "$device")" -derivedDataPath "$work/derived-shots" \
        -parallel-testing-enabled NO "-only-testing:StoreShotsTests/$only") >"$log" 2>&1 && return
    grep -E "error:|failed" "$log" | cut -c1-400 | sort -u | head -20
    return 1
}

build() {
    local free_gb
    free_gb=$(df -g "$HOME" | awk 'NR==2 {print $4}')
    ((free_gb >= min_free_gb)) || { echo "Only $free_gb GB free" >&2; return 75; }
    (cd "$ios" && xcodegen generate --quiet)
    (cd "$here" && xcodegen generate --quiet)
    (cd "$ios" && xcodebuild build -project Receptor.xcodeproj -scheme Receptor -configuration Debug -jobs $build_jobs \
        -destination "generic/platform=iOS Simulator" ARCHS=arm64 -derivedDataPath "$work/derived-app" >"$work/build-app.log" 2>&1)
    (cd "$here" && xcodebuild build-for-testing -project StoreShots.xcodeproj -scheme StoreShots -jobs $build_jobs \
        -destination "generic/platform=iOS Simulator" ARCHS=arm64 -derivedDataPath "$work/derived-shots" >"$work/build-shots.log" 2>&1)
}

find_storage() {
    echo "$(xcrun simctl get_app_container "$1" "$app_id" group.app.receptor.ios)/Receptor"
}

stage() {
    local udid=$1
    xcrun simctl terminate "$udid" "$app_id" 2>/dev/null || true
    xcrun simctl uninstall "$udid" "$app_id"
    xcrun simctl install "$udid" "$work/derived-app/Build/Products/Debug-iphonesimulator/Receptor.app"
    for service in calendar contacts reminders; do
        xcrun simctl privacy "$udid" grant "$service" "$app_id"
    done
    xcrun simctl ui "$udid" appearance light
    xcrun simctl ui "$udid" content_size large
    xcrun simctl status_bar "$udid" override --time 9:41 --batteryState discharging --batteryLevel 100 \
        --dataNetwork wifi --wifiMode active --wifiBars 3 --cellularMode active --cellularBars 4 --operatorName ""
    python3 -c 'import json, secrets; print(json.dumps({"agent": secrets.token_hex(5), "token": secrets.token_hex(32)}))' >"$work/settings.json"
    mkdir -p "$(find_storage "$udid")"
}

write_states() {
    local home_entries activity_entries
    read -r home_entries activity_entries <<<"$(find_entry_counts "$1")"
    rm -rf "$work/states"
    python3 "$here/seed_state.py" "$work/states" "$work/settings.json" "$home_entries" "$activity_entries"
}

run_staged() {
    write_states "$1" && TEST_RUNNER_SHOTS_ZONE=$(build_zone) run_tests "$1" "$2"
}

build_zone() {
    python3 -c 'import time
minutes = (9 * 60 + 40 - int(time.time() // 60)) % 1440
minutes -= 1440 if minutes > 14 * 60 else 0
print("GMT%s%02d%02d" % ("-" if minutes < 0 else "+", *divmod(abs(minutes), 60)))'
}

shutter() {
    local udid=$1 folder=$2 request name
    while true; do
        for request in "$work/shutter"/*; do
            [[ -e "$request" ]] || continue
            name=$(basename "$request")
            xcrun simctl io "$udid" screenshot --type=png --mask=ignored "$work/$name.png" >/dev/null 2>&1
            magick "$work/$name.png" -alpha off -define png:color-type=2 "$folder/$name.png"
            rm "$request"
        done
        sleep 0.1
    done
}

check() {
    local folder="$output/$1" name found
    for name in 1-home 2-share 3-health 4-mode 5-approval 6-activity 7-pause; do
        found=$(magick identify -format '%wx%h %[channels]' "$folder/$name.png")
        echo "$1/$name.png $found"
        [[ "$found" == "$(find_size "$1") srgb"* && "$found" != *a* ]] || { echo "Wrong size or alpha" >&2; return 1; }
    done
}

take() {
    local device=$1 udid status=0
    udid=$(get_udid "$device")
    if lsof -nP -iTCP:8765 -sTCP:LISTEN >/dev/null 2>&1; then
        echo "Port 8765 is in use: close the other Receptor first" >&2
        return 75
    fi
    if ! has_fresh_history "$device"; then
        echo "Run create $device first: its Apple Health history is missing or over $max_history_minutes minutes old" >&2
        return 75
    fi
    stage "$udid"
    rm -rf "$work/shutter"
    mkdir -p "$work/shutter" "$output/$device"
    shutter "$udid" "$output/$device" &
    local shutter_job=$!
    export TEST_RUNNER_SHOTS_TOKEN TEST_RUNNER_SHOTS_AGENT TEST_RUNNER_SHOTS_STORAGE
    TEST_RUNNER_SHOTS_TOKEN=$(plutil -extract token raw "$work/settings.json")
    TEST_RUNNER_SHOTS_AGENT=$(plutil -extract agent raw "$work/settings.json")
    TEST_RUNNER_SHOTS_STORAGE=$(find_storage "$udid")
    export TEST_RUNNER_SHOTS_SHUTTER="$work/shutter" TEST_RUNNER_SHOTS_STATES="$work/states"
    { run_staged "$device" HealthStageTests/testShareTheHistory && run_staged "$device" StoreShotsTests; } || status=1
    kill $shutter_job
    wait $shutter_job 2>/dev/null || true
    xcrun simctl terminate "$udid" "$app_id" 2>/dev/null || true
    ((status == 0)) || return 1
    chmod 644 "$output/$device"/*.png
    check "$device"
}

clean() {
    local device
    for device in iphone ipad-13; do
        [[ -s "$work/$device.udid" ]] || continue
        xcrun simctl shutdown "$(get_udid "$device")" 2>/dev/null || true
        xcrun simctl delete "$(get_udid "$device")"
        rm -f "$work/$device.udid" "$work/$device.seeded"
    done
    rm -rf "$work/settings.json" "$work/states"
}

mkdir -p "$work"
case "${1:-}" in
    build | clean) "$1" ;;
    create | take | check) find_type "${2:-}" >/dev/null && "$1" "$2" ;;
    *) echo "Usage: $0 build | create|take|check <iphone|ipad-13> | clean" >&2; exit 64 ;;
esac
