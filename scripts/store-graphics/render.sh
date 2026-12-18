#!/usr/bin/env bash
# Renders the Play Store graphics into fastlane/metadata/android/en-US/images/:
# icon.png (512, from icon.svg), featureGraphic.png (1024x500) and
# phoneScreenshots/1..6.png (2160x3840 frames around docs/store-raw/<n>.png).
# Needs rsvg-convert, chromium and ImageMagick. Edit captions in screens.html.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
root=$(cd "$here/../.." && pwd)
out="$root/fastlane/metadata/android/en-US/images"
mkdir -p "$out/phoneScreenshots"

rsvg-convert -w 512 -h 512 "$here/icon.svg" -o "$out/icon.png"

shoot() { # url width height scale out
  chromium --headless=new --disable-gpu --hide-scrollbars --no-first-run \
    --force-device-scale-factor="$4" --window-size="$2,$3" \
    --virtual-time-budget=3000 --screenshot="$5" "$1" 2>/dev/null
}

tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

# Feature graphic must be exactly 1024x500 with no alpha.
shoot "file://$here/feature.html" 1024 500 2 "$tmp/feature.png"
magick "$tmp/feature.png" -resize 1024x500 -alpha off "$out/featureGraphic.png"

for n in 1 2 3 4 5 6; do
  shoot "file://$here/screens.html?n=$n" 1080 1920 2 "$tmp/s$n.png"
  magick "$tmp/s$n.png" -alpha off -strip "$out/phoneScreenshots/$n.png"
done
ls -la "$out" "$out/phoneScreenshots"
