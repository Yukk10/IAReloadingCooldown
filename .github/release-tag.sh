#!/usr/bin/env bash
set -euo pipefail

# Retrying the same merge must not allocate another version.
pattern='^v[0-9]+[.][0-9]+[.][0-9]+$'
existing=$(git tag --points-at HEAD | awk -v re="$pattern" '$0 ~ re' | sort -V | tail -1)
if [[ -n "$existing" ]]; then
  echo "$existing"
  exit 0
fi

base="v$(sed -n 's/^version=//p' gradle.properties)"
[[ "$base" =~ $pattern ]] || { echo "Expected version=X.Y.Z in gradle.properties" >&2; exit 1; }
latest=$(git tag | awk -v re="$pattern" '$0 ~ re' | sort -V | tail -1)
if [[ -z "$latest" || "$(printf '%s\n' "$base" "$latest" | sort -V | tail -1)" != "$latest" ]]; then
  echo "$base"
else
  patch=${latest##*.}
  echo "${latest%.*}.$((10#$patch + 1))"
fi
