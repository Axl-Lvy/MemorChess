#!/bin/bash
# PreToolUse hook on `git commit`: CI rejects unformatted Kotlin (`ktfmtCheck`), so refuse the
# commit here and tell Claude to format first. Commits that touch no Kotlin skip the check.
set -uo pipefail

cwd=$(jq -r '.cwd // empty')
cd "${cwd:-$CLAUDE_PROJECT_DIR}" || exit 0

if ! git status --porcelain | grep -qE '\.kts?$'; then
  exit 0
fi

if output=$(./gradlew ktfmtCheck -q 2>&1); then
  exit 0
fi

# A Gradle failure unrelated to formatting (no network, no JDK) must not block every commit.
if ! grep -q '\[ktfmt\]' <<<"$output"; then
  echo "ktfmtCheck could not run; commit not checked for formatting." >&2
  exit 1
fi

{
  echo "ktfmtCheck failed. Run ./gradlew ktfmtFormat, stage the reformatted files, then commit again."
  echo "$output" | tail -n 20
} >&2
exit 2
