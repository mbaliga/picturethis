#!/usr/bin/env bash
# Prints small copies of the screenshots into the log, between markers, so they can be looked at without the artifact.
set -uo pipefail
command -v convert >/dev/null || sudo apt-get install -y -qq imagemagick >/dev/null
for f in shots/*.png; do
  [ -e "$f" ] || continue
  n=$(basename "$f" .png)
  convert "$f" -resize '430x1000>' -strip -quality 70 "/tmp/$n.jpg"
  echo "SHOT-BEGIN $n"
  base64 -w 200 "/tmp/$n.jpg"
  echo "SHOT-END $n"
done
