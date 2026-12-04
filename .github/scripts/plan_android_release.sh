#!/bin/bash
# Decides the next nightly Android release from the checked-out HEAD and its tags. Writes
# skip, name, code, tag, last and target as key=value lines to $GITHUB_OUTPUT (stdout locally).
set -euo pipefail

out="${GITHUB_OUTPUT:-/dev/stdout}"

prefix=$(grep '^memorchess.versionPrefix=' gradle.properties | cut -d= -f2 || true)
if [ -z "$prefix" ]; then
  echo "memorchess.versionPrefix is missing from gradle.properties" >&2
  exit 1
fi

target=$(git rev-parse HEAD)
last=$(git describe --tags --abbrev=0 --match 'v*' 2>/dev/null || true)

if [ -n "$last" ] && [ "$(git rev-list -n1 "$last")" = "$target" ]; then
  echo "skip=true" >>"$out"
  exit 0
fi

n=$(git tag -l "v${prefix}.*" | wc -l)
name="${prefix}.${n}"
if git rev-parse -q --verify "refs/tags/v${name}" >/dev/null; then
  echo "Tag v${name} already exists: the count of v${prefix}.* tags no longer matches the next release number" >&2
  exit 1
fi
{
  echo "skip=false"
  echo "name=${name}"
  echo "code=$(git rev-list --count HEAD)"
  echo "tag=v${name}"
  echo "last=${last}"
  echo "target=${target}"
} >>"$out"
