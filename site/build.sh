#!/usr/bin/env bash
set -euo pipefail

site="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
src="$site/src"
out="$site/dist"
docs_out="$site/dist-docs"
repository="https://github.com/$(sed -n 's/^receptor\.repository=//p' "$site/../apps/android/gradle.properties")"

front_matter_field() {
  head -n 2 "$2" | sed -n "s/^$1: //p"
}

route_of() {
  case "$1" in
    index) echo "/" ;;
    *) echo "/$1" ;;
  esac
}

insert_file_at() {
  sed -e "/{{$1}}/{r $2" -e 'd}'
}

insert_partials() {
  local text partial
  text="$(cat)"
  for partial in "$src"/partials/*; do
    if [[ "$(basename "$partial")" == free-requests.html || "$(basename "$partial")" == free-data.html ]]; then
      continue
    fi
    if [[ "$(basename "$partial")" == docs-nav.html && -n "${docs_nav:-}" ]]; then
      partial="$docs_nav"
      text="$(insert_file_at docs-nav "$partial" <<<"$text")"
    else
      text="$(insert_file_at "$(basename "${partial%.*}")" "$partial" <<<"$text")"
    fi
  done
  text="${text//\{\{free-requests\}\}/$(<"$src/partials/free-requests.html")}"
  text="${text//\{\{free-data\}\}/$(<"$src/partials/free-data.html")}"
  text="${text//\{\{repository\}\}/$repository}"
  printf '%s\n' "$text"
}

rm -rf "$out"
mkdir -p "$out"
cp -R "$src/assets/." "$out/"
if [[ -n "${RECEPTOR_APK:-}" ]]; then
  mkdir -p "$out/download"
  cp "$RECEPTOR_APK" "$out/download/receptor.apk"
fi
if [[ -n "${RECEPTOR_CONNECTION_APK:-}" ]]; then
  mkdir -p "$out/download"
  cp "$RECEPTOR_CONNECTION_APK" "$out/download/receptor-connection.apk"
fi
if [[ -n "${RECEPTOR_APK_DIR:-}" ]]; then
  mkdir -p "$out/download"
  cp "$RECEPTOR_APK_DIR"/receptor-[0-9]*.apk "$out/download/receptor.apk"
  cp "$RECEPTOR_APK_DIR"/receptor-connection-*.apk "$out/download/receptor-connection.apk"
  cp "$RECEPTOR_APK_DIR/screen-release.apk" "$out/download/receptor-screen.apk"
  cp "$RECEPTOR_APK_DIR/pin-release.apk" "$out/download/receptor-pin-unlock.apk"
  cp "$RECEPTOR_APK_DIR/sms-release.apk" "$out/download/receptor-texts.apk"
  for network in offline online; do
    for number in 1 2 3 4; do
      cp "$RECEPTOR_APK_DIR/sandbox-apks/sandbox-$network$number.apk" "$out/download/"
    done
  done
fi
body="$(mktemp)"
nav="$(mktemp)"
styles="$(mktemp)"
trap 'rm -f "$body" "$nav" "$styles"' EXIT

render_pages() {
  local pages="$1" layout="$2" destination="$3" page name title description route docs_nav
  for page in "$pages"/*.html; do
    [[ -f "$page" ]] || { echo "No pages found in $pages" >&2; return 1; }
    name="$(basename "$page" .html)"
    title="$(front_matter_field title "$page")"
    description="$(front_matter_field description "$page")"
    if [[ -z "$title" || -z "$description" ]]; then
      echo "$page needs a title line and a description line" >&2
      return 1
    fi
    route="$(route_of "${4:-}$name")"
    docs_nav=""
    if [[ "$pages" == "$src/docs" && -f "$src/partials/docs-nav.html" ]]; then
      sed "s|<a href=\"$route\">|<a href=\"$route\" aria-current=\"page\">|" "$src/partials/docs-nav.html" >"$nav"
      docs_nav="$nav"
    fi
    title="$(printf '%s' "$title" | sed 's/[\\&|]/\\&/g')"
    description="$(printf '%s' "$description" | sed 's/[\\&|]/\\&/g')"
    : >"$styles"
    tail -n +3 "$page" | insert_partials |
      sed -e '/^[[:space:]]*<link rel="stylesheet"[^>]*>[[:space:]]*$/{' -e "w $styles" -e 'd' -e '}' >"$body"
    sed -e '/href="\/site.css"/r '"$styles" -e "s|{{title}}|$title|" -e "s|{{description}}|$description|" -e "s|{{route}}|$route|" "$layout" |
      insert_file_at body "$body" |
      insert_partials >"$destination/$name.html"
  done
}

render_pages "$src/pages" "$src/layout.html" "$out"
mkdir -p "$out/account"
render_pages "$src/pages/account" "$src/layout.html" "$out/account" "account/"
python3 "$site/build-prompts.py"
rm -rf "$docs_out"
mkdir -p "$docs_out"
cp "$src/assets/site.css" "$src/assets/links.css" "$src/assets/favicon.svg" "$src/assets/device.js" "$src/assets/_headers" "$src/assets/docs.css" "$docs_out/"
render_pages "$src/docs" "$src/docs-layout.html" "$docs_out"
cp "$src/docs-search.js" "$docs_out/search.js"
python3 "$site/build-docs.py"
