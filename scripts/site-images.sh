#!/usr/bin/env bash
# Converts the rendered store graphics (app/src/main/play, see StoreListingTest) into
# small WebP images for the project site in docs/. Run after re-recording them.
# Needs cwebp (brew install webp).
set -euo pipefail
cd "$(dirname "$0")/.."
out=docs/assets/img
mkdir -p "$out"
for locale in de-DE en-US; do
  lang="${locale%%-*}"
  for png in app/src/main/play/listings/"$locale"/graphics/phone-screenshots/*.png; do
    n="$(basename "$png" .png)"
    cwebp -quiet -q 82 -resize 540 960 "$png" -o "$out/screen-$lang-$n.webp"
  done
  cwebp -quiet -q 85 app/src/main/play/listings/"$locale"/graphics/feature-graphic/feature.png -o "$out/feature-$lang.webp"
done
ls -l "$out"
