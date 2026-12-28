#!/usr/bin/env bash
set -euo pipefail

readonly PROTOCOL=protocol/relay.json
readonly SANDBOXES_PROTOCOL=protocol/sandboxes.json
readonly APK_CONTENT_TYPE=application/vnd.android.package-archive
readonly EMPTY_SHA256=e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855

fail() {
    echo "update-feed: $*" >&2
    exit 1
}

usage() {
    cat >&2 <<'EOF'
usage: tools/update-feed.sh write <apk> <runtime apk> <sandbox APK directory> <version> <build> <commit> <date> <out directory>
       tools/update-feed.sh upload <out directory>

write    Puts the APKs and latest.json in the out directory under the object names
         in protocol/relay.json. The entry names each APK's size and SHA-256.
         Its notes list is always empty.
upload   PUTs the APKs, then latest.json, to an S3 bucket with plain SigV4, so the
         feed never names an APK that isn't there yet. It fails and uploads nothing
         when the published latest.json already names this build or a later one.
         After a publish it deletes the APKs of every build older than the one
         the feed named before, so the bucket keeps two builds. It reads
         UPDATE_FEED_S3_ENDPOINT (https://host, no bucket), UPDATE_FEED_S3_BUCKET,
         UPDATE_FEED_S3_REGION, UPDATE_FEED_S3_ACCESS_KEY_ID and
         UPDATE_FEED_S3_SECRET_ACCESS_KEY.
Run it from the repository root.
EOF
    exit 2
}

read_protocol() {
    jq -er "$1" "$PROTOCOL"
}

object_name_for() {
    local template=$1 build=$2 slot=${3:-}
    template=${template//\{build\}/$build}
    echo "${template//\{slot\}/$slot}"
}

require_valid_build() {
    local build=$1 max_build
    [[ "$build" =~ ^[1-9][0-9]*$ ]] || fail "the build number must be a whole number"
    max_build=$(read_protocol .updates.maxBuild)
    [ "${#build}" -le "${#max_build}" ] && [ "$build" -le "$max_build" ] || fail "the build number is over $max_build"
}

require_valid_date() {
    local date=$1
    [[ "$date" =~ ^[0-9]{4}-[0-9]{2}-[0-9]{2}$ ]] && [ "$(date -u -d "$date" +%F 2>/dev/null)" = "$date" ] ||
        fail "the date must be a calendar date, year-month-day"
}

require_valid_apk() {
    local file=$1 size max_bytes
    [ -f "$file" ] || fail "no APK at $file"
    size=$(stat -c %s "$file")
    max_bytes=$(read_protocol .updates.maxApkBytes)
    [ "$size" -ge 1 ] && [ "$size" -le "$max_bytes" ] || fail "$file is $size bytes, outside 1 to $max_bytes"
}

write_feed() {
    [ $# -eq 8 ] || usage
    local apk=$1 runtime_apk=$2 sandbox_dir=$3 version=$4 build=$5 commit=$6 date=$7 out=$8
    [[ "$version" =~ ^[0-9]{1,4}\.[0-9]{1,4}\.[0-9]{1,10}$ ]] || fail "the version must be three numbers, like 0.3.61"
    require_valid_build "$build"
    [[ "$commit" =~ ^[0-9a-f]{40}$ ]] || fail "the commit must be a full lowercase SHA-1"
    require_valid_date "$date"
    require_valid_apk "$apk"
    require_valid_apk "$runtime_apk"
    local feed_object apk_object runtime_object size sha256 runtime_size runtime_sha256
    size=$(stat -c %s "$apk")
    runtime_size=$(stat -c %s "$runtime_apk")
    feed_object=$(read_protocol .updates.feedObject)
    apk_object=$(object_name_for "$(read_protocol .updates.apkObject)" "$build")
    runtime_object=$(object_name_for "$(read_protocol .updates.runtimeApkObject)" "$build")
    sha256=$(sha256sum "$apk" | cut -d ' ' -f 1)
    runtime_sha256=$(sha256sum "$runtime_apk" | cut -d ' ' -f 1)
    mkdir -p "$out/$(dirname "$apk_object")" "$out/$(dirname "$runtime_object")"
    cp "$apk" "$out/$apk_object"
    cp "$runtime_apk" "$out/$runtime_object"
    local slots slot input_template object_template file object slot_size sandboxes='{}'
    slots=$(list_slots)
    input_template=$(read_protocol .updates.sandboxApkInput)
    object_template=$(read_protocol .updates.sandboxApkObject)
    while IFS= read -r slot; do
        file="$sandbox_dir/$(object_name_for "$input_template" "$build" "$slot")"
        require_valid_apk "$file"
        slot_size=$(stat -c %s "$file")
        object=$(object_name_for "$object_template" "$build" "$slot")
        mkdir -p "$out/$(dirname "$object")"
        cp "$file" "$out/$object"
        sandboxes=$(jq --arg slot "$slot" --argjson size "$slot_size" \
            --arg sha256 "$(sha256sum "$file" | cut -d ' ' -f 1)" '. + {($slot): {size: $size, sha256: $sha256}}' <<< "$sandboxes")
    done <<< "$slots"
    jq -n \
        --argjson sandboxes "$sandboxes" --arg version "$version" --argjson build "$build" --arg commit "$commit" --arg date "$date" \
        --argjson size "$size" --arg sha256 "$sha256" --argjson runtime_size "$runtime_size" --arg runtime_sha256 "$runtime_sha256" \
        '{version: $version, build: $build, commit: $commit, date: $date, notes: [], size: $size, sha256: $sha256,
          runtime: {size: $runtime_size, sha256: $runtime_sha256}, sandboxes: $sandboxes}' \
        > "$out/$feed_object"
    echo "update-feed: wrote $feed_object and the APKs"
}

list_slots() {
    jq -er '.slots | keys[]' "$SANDBOXES_PROTOCOL"
}

require_upload_settings() {
    local name
    for name in UPDATE_FEED_S3_ENDPOINT UPDATE_FEED_S3_BUCKET UPDATE_FEED_S3_REGION UPDATE_FEED_S3_ACCESS_KEY_ID UPDATE_FEED_S3_SECRET_ACCESS_KEY; do
        [ -n "${!name:-}" ] || fail "$name is not set"
    done
    [[ "$UPDATE_FEED_S3_ENDPOINT" =~ ^https://[^/]+$ ]] || fail "UPDATE_FEED_S3_ENDPOINT must be https://host with no path"
}

call_s3() {
    printf 'user = "%s:%s"\n' "$UPDATE_FEED_S3_ACCESS_KEY_ID" "$UPDATE_FEED_S3_SECRET_ACCESS_KEY" |
        curl --config - --silent --show-error --aws-sigv4 "aws:amz:$UPDATE_FEED_S3_REGION:s3" "$@"
}

find_published_build() {
    local feed_object=$1 body status
    body=$(mktemp)
    status=$(call_s3 -H "x-amz-content-sha256: $EMPTY_SHA256" --output "$body" --write-out '%{http_code}' \
        "$UPDATE_FEED_S3_ENDPOINT/$UPDATE_FEED_S3_BUCKET/$feed_object")
    case "$status" in
        200) jq -er .build "$body" ;;
        404) echo 0 ;;
        *) fail "reading the published $feed_object answered $status" ;;
    esac
    rm -f "$body"
}

put_object() {
    local file=$1 object=$2 content_type=$3 sha256 body
    sha256=$(sha256sum "$file" | cut -d ' ' -f 1)
    if ! body=$(call_s3 --fail-with-body -H "x-amz-content-sha256: $sha256" -H "Content-Type: $content_type" \
        --upload-file "$file" "$UPDATE_FEED_S3_ENDPOINT/$UPDATE_FEED_S3_BUCKET/$object"); then
        [ -z "$body" ] || printf '%s\n' "$body" >&2
        fail "uploading $object failed"
    fi
    echo "update-feed: uploaded $object"
}

delete_object() {
    local object=$1 body
    if ! body=$(call_s3 --fail-with-body -X DELETE -H "x-amz-content-sha256: $EMPTY_SHA256" \
        "$UPDATE_FEED_S3_ENDPOINT/$UPDATE_FEED_S3_BUCKET/$object"); then
        [ -z "$body" ] || printf '%s\n' "$body" >&2
        fail "deleting $object failed"
    fi
    echo "update-feed: deleted $object"
}

list_apk_objects() {
    local prefix=$1 token="" page query
    while :; do
        query="list-type=2&prefix=$(jq -rn --arg v "$prefix" '$v | @uri')"
        [ -z "$token" ] || query="$query&continuation-token=$(jq -rn --arg v "$token" '$v | @uri')"
        page=$(call_s3 --fail-with-body -H "x-amz-content-sha256: $EMPTY_SHA256" \
            "$UPDATE_FEED_S3_ENDPOINT/$UPDATE_FEED_S3_BUCKET?$query") || fail "listing $prefix failed"
        grep -o '<Key>[^<]*</Key>' <<< "$page" | sed -e 's|^<Key>||' -e 's|</Key>$||' || true
        grep -q '<IsTruncated>true</IsTruncated>' <<< "$page" || return 0
        token=$(grep -o '<NextContinuationToken>[^<]*</NextContinuationToken>' <<< "$page" |
            sed -e 's|^<NextContinuationToken>||' -e 's|</NextContinuationToken>$||')
        [ -n "$token" ] || fail "listing $prefix was cut short with no continuation token"
    done
}

find_build_in_object_name() {
    local object=$1 template=$2 prefix suffix build
    prefix=${template%%\{build\}*}
    suffix=${template#*\{build\}}
    [[ "$object" == "$prefix"* && "$object" == *"$suffix" ]] || return 0
    build=${object#"$prefix"}
    build=${build%"$suffix"}
    [[ "$build" =~ ^[1-9][0-9]{0,9}$ ]] && echo "$build"
    return 0
}

find_apk_object_build() {
    local object=$1 slot build
    build=$(find_build_in_object_name "$object" "$(read_protocol .updates.apkObject)")
    if [ -z "$build" ]; then
        build=$(find_build_in_object_name "$object" "$(read_protocol .updates.runtimeApkObject)")
    fi
    if [ -z "$build" ]; then
        while IFS= read -r slot; do
            build=$(find_build_in_object_name "$object" "$(object_name_for "$(read_protocol .updates.sandboxApkObject)" "{build}" "$slot")")
            [ -z "$build" ] || break
        done <<< "$(list_slots)"
    fi
    echo "$build"
}

delete_builds_older_than() {
    local oldest_kept=$1 apk_template prefix objects object build deleted=0
    apk_template=$(read_protocol .updates.apkObject)
    prefix=${apk_template%%/*}/
    objects=$(list_apk_objects "$prefix")
    while IFS= read -r object; do
        [ -n "$object" ] || continue
        build=$(find_apk_object_build "$object")
        if [ -n "$build" ] && [ "$build" -lt "$oldest_kept" ]; then
            delete_object "$object"
            deleted=$((deleted + 1))
        fi
    done <<< "$objects"
    echo "update-feed: deleted $deleted APKs older than build $oldest_kept"
}

upload_feed() {
    [ $# -eq 1 ] || usage
    local out=$1 feed_object build published
    require_upload_settings
    feed_object=$(read_protocol .updates.feedObject)
    [ -f "$out/$feed_object" ] || fail "no $feed_object in $out: run write first"
    build=$(jq -er .build "$out/$feed_object")
    published=$(find_published_build "$feed_object")
    if [ "$published" -ge "$build" ]; then
        fail "build $published is already published, so build $build can't be"
    fi
    local object slot slots template
    object=$(object_name_for "$(read_protocol .updates.apkObject)" "$build")
    put_object "$out/$object" "$object" "$APK_CONTENT_TYPE"
    object=$(object_name_for "$(read_protocol .updates.runtimeApkObject)" "$build")
    put_object "$out/$object" "$object" "$APK_CONTENT_TYPE"
    slots=$(list_slots)
    template=$(read_protocol .updates.sandboxApkObject)
    while IFS= read -r slot; do
        object=$(object_name_for "$template" "$build" "$slot")
        put_object "$out/$object" "$object" "$APK_CONTENT_TYPE"
    done <<< "$slots"
    put_object "$out/$feed_object" "$feed_object" application/json
    [ "$published" -eq 0 ] || delete_builds_older_than "$published"
}

[ -f "$PROTOCOL" ] || fail "run it from the repository root"
case "${1:-}" in
    write) shift; write_feed "$@" ;;
    upload) shift; upload_feed "$@" ;;
    *) usage ;;
esac
