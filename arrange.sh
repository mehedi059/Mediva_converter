#!/usr/bin/env bash
# Turns flat files into the real project folders.
# "__" in a file name means "/" (example: app__src__main__AndroidManifest.xml -> app/src/main/AndroidManifest.xml)
set -e
for f in *__*; do
  [ -f "$f" ] || continue
  d="${f//__//}"
  mkdir -p "$(dirname "$d")"
  mv "$f" "$d"
done
echo "Project arranged."
