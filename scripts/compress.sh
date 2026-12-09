#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../dist"
# Preserve exact signed APK bytes. Compare lossless outer archives, not
# rewritten APK contents; recompression of an already-deflated APK may help little.
for part in engine universal; do
 xz -9e -T1 -k -f "$part.apk"
 7z a -t7z -mx=9 -m0=LZMA2 -md=64m -ms=on "$part.apk.7z" "$part.apk" >/dev/null
 xz -dc "$part.apk.xz" | cmp - "$part.apk"
 7z x -so "$part.apk.7z" "$part.apk" | cmp - "$part.apk"
 # Keep only a genuinely smaller compressed alternative.
 best="$part.apk"
 for candidate in "$part.apk.xz" "$part.apk.7z"; do
  if (( $(stat -c%s "$candidate") < $(stat -c%s "$best") )); then best="$candidate"; fi
 done
 for candidate in "$part.apk.xz" "$part.apk.7z"; do [[ "$candidate" == "$best" ]] || rm "$candidate"; done
 echo "$part: best=$best ($(stat -c%s "$best") bytes)"
done
sha256sum *.apk *.xz *.7z 2>/dev/null > SHA256SUMS || true
ls -lh
