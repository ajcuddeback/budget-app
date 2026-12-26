#!/usr/bin/env bash
# Install the pinned Flutter release on a CI runner and put it on the PATH of the later steps.
#
# CI ONLY: it writes to $RUNNER_TEMP and $GITHUB_PATH. Flutter's own release archive, checked
# against a pinned hash, rather than a third-party setup action: one less party's code running in
# CI. Pinned three ways, all from the job's environment (.github/workflows/ci.yml): the version
# names it, FLUTTER_SHA256 proves the bytes (from the release index at
# storage.googleapis.com/flutter_infra_release/releases/releases_linux.json), and the framework
# revision is checked after install. Bump all three together.
set -euo pipefail
: "${FLUTTER_VERSION:?}" "${FLUTTER_SHA256:?}" "${FLUTTER_REVISION:?}" "${RUNNER_TEMP:?}" "${GITHUB_PATH:?}"

archive="flutter_linux_${FLUTTER_VERSION}-stable.tar.xz"
curl -fsSL --retry 3 -o "$RUNNER_TEMP/$archive" \
  "https://storage.googleapis.com/flutter_infra_release/releases/stable/linux/$archive"
echo "$FLUTTER_SHA256  $RUNNER_TEMP/$archive" | sha256sum --check --strict -
# --no-same-owner: run as root, tar would keep the archive's owner, and git (which flutter runs on
# its own checkout) then refuses the tree as "dubious ownership".
tar --no-same-owner -xJf "$RUNNER_TEMP/$archive" -C "$RUNNER_TEMP"
rm "$RUNNER_TEMP/$archive"

read -r version revision < <("$RUNNER_TEMP/flutter/bin/flutter" --version --machine \
  | python3 -I -c 'import json,sys; d=json.load(sys.stdin); print(d["frameworkVersion"], d["frameworkRevision"])')
if [ "$version" != "$FLUTTER_VERSION" ] || [ "$revision" != "$FLUTTER_REVISION" ]; then
  echo "::error::Expected Flutter $FLUTTER_VERSION at $FLUTTER_REVISION, got $version at $revision" >&2
  exit 1
fi
echo "Flutter $version at $revision"
echo "$RUNNER_TEMP/flutter/bin" >> "$GITHUB_PATH"
