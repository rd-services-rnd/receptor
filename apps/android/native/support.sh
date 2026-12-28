# shellcheck shell=bash
log()  { printf '\n==> %s\n' "$*" >&2; }
warn() { printf 'warning: %s\n' "$*" >&2; }
die()  { printf 'error: %s\n' "$*" >&2; exit 1; }

fetch() {
  local url=$1 sha=$2 name=${3:-${1##*/}}
  local f="$DL/$name"
  mkdir -p "$DL"
  if [[ ! -f $f ]] || ! echo "$sha  $f" | sha256sum -c --quiet - 2>/dev/null; then
    log "downloading $name"
    curl -fL "${RETRY_THROUGH_RELEASE_HOST_OUTAGES[@]}" --connect-timeout 30 -o "$f.part" "$url" \
      || die "download failed for $name ($url)"
    mv "$f.part" "$f"
  fi
  echo "$sha  $f" | sha256sum -c --quiet - || die "sha256 mismatch for $name"
  printf '%s' "$f"
}

check_license() {
  cmp -s "$2" "$LICENSES/$1.txt" || die "$LICENSES/$1.txt doesn't match the licence in $1's source; copy $2 over it"
}

needed_of() {
  "$READELF" -d "$1" | sed -n 's/.*(NEEDED).*\[\(.*\)\].*/\1/p' | tr '\n' ' ' | sed 's/ $//'
}

check_bin() {
  local f="$OUT/lib$1.so" lib desc
  [[ -f $f ]] || die "$f missing"
  desc=$(file -b "$f")
  [[ $desc == *"ELF 64-bit LSB pie executable, ARM aarch64"* ]] || die "lib$1.so is not an aarch64 PIE: $desc"
  local captured_elf_headers
  captured_elf_headers=$("$READELF" -h -l "$f")
  [[ $captured_elf_headers == *"Type:"*"DYN (Shared object file)"* ]] || die "lib$1.so is not position independent"
  [[ $captured_elf_headers == *"[Requesting program interpreter: /system/bin/linker64]"* ]] \
    || die "lib$1.so does not use the bionic linker"
  for lib in $(needed_of "$f"); do
    [[ " $ALLOWED_NEEDED " == *" $lib "* ]] || die "lib$1.so needs $lib, which Android does not provide"
  done
}

summary() {
  printf '\n%-22s %10s  %s\n' "BINARY" "SIZE" "NEEDED"
  printf '%-22s %10s  %s\n' "------" "----" "------"
  local f
  for f in "$OUT"/lib*.so; do
    [[ -f $f ]] || continue
    printf '%-22s %10s  %s\n' "${f##*/}" "$(du -h "$f" | cut -f1)" "$(needed_of "$f")"
  done
}
