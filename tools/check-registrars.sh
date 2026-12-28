#!/usr/bin/env bash
set -euo pipefail

apk=$1
build_tools=$2
manifest=$("$build_tools/aapt2" dump xmltree --file AndroidManifest.xml "$apk")
registrars=$(grep -oE 'com\.google\.firebase\.components:[A-Za-z0-9_.$]+' <<< "$manifest" | cut -d: -f2 | sort -u)
[[ -n "$registrars" ]] || { echo "::error::$apk declares no component registrars"; exit 1; }
creatable=$("$build_tools/dexdump" "$apk" | awk -F"'" '
  /Class descriptor/ { class = $2 }
  /^      name / { name = $2 }
  /^      type / && name == "<init>" && $2 == "()V" { print class }
')
missing=0
while read -r registrar; do
  if ! grep -Fxq "L${registrar//.//};" <<< "$creatable"; then
    echo "::error::$registrar lost the constructor that ML Kit creates it with"
    missing=1
  fi
done <<< "$registrars"
exit "$missing"
