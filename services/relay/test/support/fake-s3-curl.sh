#!/usr/bin/env bash
set -euo pipefail

cat > /dev/null
output=""
upload=""
method=""
url=""
while [ $# -gt 0 ]; do
    case "$1" in
        --output) output=$2; shift 2 ;;
        --upload-file) upload=$2; shift 2 ;;
        -X) method=$2; shift 2 ;;
        --config | --aws-sigv4 | -H | --write-out) shift 2 ;;
        -*) shift ;;
        *) url=$1; shift ;;
    esac
done
object=${url#"$UPDATE_FEED_S3_ENDPOINT/$UPDATE_FEED_S3_BUCKET/"}

if [[ "$url" == *"?list-type=2&"* ]]; then
    printf '<ListBucketResult>'
    if [ -n "${FAKE_S3_LISTED_OBJECTS:-}" ]; then
        while IFS= read -r key; do printf '<Contents><Key>%s</Key></Contents>' "$key"; done <<< "$FAKE_S3_LISTED_OBJECTS"
    fi
    printf '<IsTruncated>false</IsTruncated></ListBucketResult>\n'
    exit 0
fi

if [ "$method" = DELETE ]; then
    printf '%s\n' "$object" >> "$FAKE_S3_DELETE_LOG"
    exit 0
fi

if [ -n "$output" ]; then
    if [ -n "${FAKE_S3_PUBLISHED_BUILD:-}" ]; then
        printf '{"build":%s}\n' "$FAKE_S3_PUBLISHED_BUILD" > "$output"
        printf 200
    else
        printf 404
    fi
    exit 0
fi

if [ -n "$upload" ]; then
    if [ "${FAKE_S3_REFUSED_OBJECT:-}" = "$object" ]; then
        printf '%s\n' "$FAKE_S3_REFUSAL_BODY"
        exit 22
    fi
    printf '%s\n' "$object" >> "$FAKE_S3_PUT_LOG"
fi
