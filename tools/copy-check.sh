#!/usr/bin/env bash
# No on-screen string over 90 characters unless it is a `.help` text or on the commented allowlist.
#   tools/copy-check.sh              check frontend/src/i18n/en.json and mobile/l10n/mobile.en.json
#   tools/copy-check.sh --selfcheck  prove the check refuses what it should
# The rule is in design/README.md ("Copy"); the limit and the allowlist are in copy-check.mjs.
set -euo pipefail
cd "$(dirname "$0")/.."
exec node tools/copy-check.mjs "$@"
