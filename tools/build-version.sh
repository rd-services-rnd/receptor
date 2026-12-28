#!/usr/bin/env bash
set -euo pipefail

readonly PUBLIC_BUILD_BASE=100000

public_repository=$(sed -n 's/^receptor\.repository=//p' apps/android/gradle.properties)
[ -n "$public_repository" ] || { echo "build-version: no receptor.repository" >&2; exit 1; }
base=0
[ "$GITHUB_REPOSITORY" != "$public_repository" ] || base=$PUBLIC_BUILD_BASE
build=$((base + GITHUB_RUN_NUMBER))
echo "build=$build"
echo "version=0.3.$build"
