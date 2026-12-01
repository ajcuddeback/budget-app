#!/usr/bin/env bash
# Prints the release version when VERSION is a plain MAJOR.MINOR.PATCH and every copy of it agrees;
# otherwise says what disagrees on stderr and exits 1. Run by tools/verify.sh and by
# .github/workflows/release.yml, so the gate and the release refuse the same mistakes.
#
# VERSION is the release. The backend, the web app and the phone each keep a copy where their own
# tooling reads it, and a copy that disagrees ships a build that names the wrong release.
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

release=$(tr -d '[:space:]' 2>/dev/null < VERSION || true)
if ! [[ "$release" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "VERSION says '$release', not MAJOR.MINOR.PATCH" >&2
  exit 1
fi

# shellcheck disable=SC2016 # sed's own $ (last line, end of line), not the shell's
version_copies=(
  "backend/pom.xml=$(sed -n '/<\/parent>/,${s:^  <version>\(.*\)</version>$:\1:p;}' backend/pom.xml | head -1)"
  "frontend/package.json=$(sed -n 's/^  "version": "\(.*\)",$/\1/p' frontend/package.json)"
  "mobile/pubspec.yaml=$(sed -n 's/^version: \([^+]*\)+[0-9][0-9]*$/\1/p' mobile/pubspec.yaml)"
  "mobile/lib/core/config/app_version.dart=$(sed -n "s/^const appVersion = '\(.*\)';$/\1/p" mobile/lib/core/config/app_version.dart)"
)
bad=0
for copy in "${version_copies[@]}"; do
  if [ "${copy#*=}" != "$release" ]; then
    echo "${copy%%=*} says '${copy#*=}', VERSION says '$release'" >&2
    bad=1
  fi
done
[ "$bad" -eq 0 ] || exit 1
printf '%s\n' "$release"
