#!/usr/bin/env bash
# Prints the small screenshots into the log, between markers, so they can be looked at without the artifact.
set -uo pipefail
for f in shots/*.jpg; do
  [ -e "$f" ] || continue
  n=$(basename "$f" .jpg)
  echo "SHOT-BEGIN $n"
  base64 -w 200 "$f"
  echo "SHOT-END $n"
done
