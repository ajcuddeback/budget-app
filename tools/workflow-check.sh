#!/usr/bin/env bash
# Guards on the GitHub Actions workflows, run by tools/verify.sh in every stage.
#
#   tools/workflow-check.sh [dir]     check the workflows in dir (default .github/workflows)
#   tools/workflow-check.sh --selfcheck
#                                     prove each rule refuses the mistake it exists for
#
# Rules (issue #38, ADR-0047):
#   1. Every `uses:` names a full 40-character commit SHA, never a tag or a branch.
#   2. No workflow passes the whole secrets context anywhere (`toJSON(secrets)`, `secrets[...]`).
#   3. The Android release-signing secrets (secrets.ANDROID_*) appear only in release-apk.yml,
#      only inside ONE of its jobs, never at workflow level, and only as a step's env mapping
#      (`NAME: ${{ secrets.ANDROID_X }}`), never inline in a script or an argument.
#   4. release-apk.yml runs on a published Release and nothing else, starts from `permissions: {}`,
#      and the job holding the secrets is granted no write permission.
#   5. release-apk.yml never turns on shell tracing, and never echoes a signing variable.
#
# A YAML-aware linter would be stricter; these are text rules on purpose, so the gate needs
# nothing that is not already installed. They rely on the two-space indentation both files use.
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

RELEASE_WORKFLOW=release-apk.yml

check() { # check <dir>; prints one line per problem, exits 1 if any
  local dir="$1" problems=0 f
  say() { printf '%s\n' "$1"; problems=1; }

  shopt -s nullglob
  local files=("$dir"/*.yml "$dir"/*.yaml)
  shopt -u nullglob
  [ ${#files[@]} -gt 0 ] || { say "no workflows found in $dir"; return 1; }

  for f in "${files[@]}"; do
    # 1. pinned actions
    while IFS= read -r line; do
      say "$(basename "$f"): action not pinned to a commit SHA: ${line#*:}"
    done < <(grep -nE '^[[:space:]]*(-[[:space:]]+)?uses:' "$f" \
               | grep -vE 'uses:[[:space:]]*[^@[:space:]]+@[0-9a-f]{40}([[:space:]]|$)' \
               | grep -vE 'uses:[[:space:]]*\./')
    # 2. the whole secrets context
    if grep -nEi 'toJSON\([[:space:]]*secrets[[:space:]]*\)|secrets\[' "$f" | grep -q .; then
      say "$(basename "$f"): passes the whole secrets context"
    fi
    # 3a. signing secrets outside the release workflow
    if [ "$(basename "$f")" != "$RELEASE_WORKFLOW" ] && grep -q 'secrets\.ANDROID_' "$f"; then
      say "$(basename "$f"): references a release-signing secret; only $RELEASE_WORKFLOW may"
    fi
  done

  local rel="$dir/$RELEASE_WORKFLOW"
  [ -f "$rel" ] || { say "$RELEASE_WORKFLOW is missing"; return 1; }

  # 3b-3d, 4 and 5 in one pass. `job` is the job a line sits in ("" before `jobs:`).
  local report
  if ! report=$(awk '
    function bad(msg) { print FILENAME ":" NR ": " msg; found = 1 }
    /^[^[:space:]#]/ { top = $1; sub(/:.*/, "", top); injobs = (top == "jobs"); job = "" }
    injobs && /^  [A-Za-z0-9_-]+:[[:space:]]*$/ { job = $1; sub(/:$/, "", job) }

    # 4. triggers: the keys directly under `on:`
    top == "on" && /^  [A-Za-z_]+:/ { t = $1; sub(/:.*/, "", t); if (t != "release") bad("trigger other than release: " t) }
    top == "on" && /types:/ { types = $0 }
    /^on:[[:space:]]*[^[:space:]#]/ { bad("`on:` must be a block naming release only") }
    /^permissions:/ { perms = $0 }

    /secrets[.]ANDROID_/ {
      if (job == "") bad("signing secret outside a job")
      else jobs_with[job] = 1
      if ($0 !~ /^[[:space:]]+[A-Z0-9_]+:[[:space:]]+[$][{][{][[:space:]]*secrets[.]ANDROID_[A-Z0-9_]+[[:space:]]*[}][}][[:space:]]*$/)
        bad("signing secret used other than as an env mapping")
    }
    job != "" && /^[[:space:]]+[a-z-]+:[[:space:]]*write/ { writes[job] = 1 }

    # 5. tracing and echoes, in anything but a comment
    /^[[:space:]]*#/ { next }
    /set[[:space:]]+-[a-wyz]*x|set[[:space:]]+-o[[:space:]]+xtrace|ACTIONS_STEP_DEBUG|ACTIONS_RUNNER_DEBUG/ { bad("shell tracing or step debug turned on") }
    /echo[[:space:]].*[$][{]?ANDROID_(KEYSTORE_BASE64|KEYSTORE_PASSWORD|KEY_PASSWORD|KEY_ALIAS)/ { bad("echoes a signing variable") }
    /printf[[:space:]].*[$][{]?ANDROID_(KEYSTORE_BASE64|KEYSTORE_PASSWORD|KEY_PASSWORD|KEY_ALIAS)/ && $0 !~ /[|][[:space:]]*base64[[:space:]]+--decode/ { bad("prints a signing variable") }

    END {
      n = 0; for (j in jobs_with) { n++; holder = j }
      if (n != 1) bad("signing secrets must be in exactly one job, found " n)
      if (n == 1 && (holder in writes)) bad("the job holding the signing secrets has a write permission: " holder)
      if (types !~ /types:[[:space:]]*[[][[:space:]]*published[[:space:]]*[]]/) bad("release trigger must be types: [published]")
      if (perms !~ /^permissions:[[:space:]]*[{][}][[:space:]]*$/) bad("workflow-level permissions must be {}")
      exit found
    }' "$rel"); then
    while IFS= read -r line; do say "$line"; done <<< "$report"
  fi
  return "$problems"
}

selfcheck() {
  local failed=0 out
  tmp=$(mktemp -d "${TMPDIR:-/tmp}/workflow-check.XXXXXX")
  trap 'rm -rf "$tmp"' EXIT

  fresh() { rm -rf "$tmp/w"; mkdir "$tmp/w"; cp .github/workflows/*.yml "$tmp/w/"; }

  fresh
  if ! out=$(check "$tmp/w"); then
    printf 'the real workflows fail the check:\n%s\n' "$out"; return 1
  fi

  # Each sabotage is one awk program run over one file. The check must refuse every one.
  local -a cases=(
    "unpinned action|ci.yml|{ if (!d && /actions\/checkout@/) { sub(/@[0-9a-f]+/, \"@v5\"); d = 1 } print }"
    "signing secret in ci.yml|ci.yml|{ print } END { print \"      KEY: \${{ secrets.ANDROID_KEY_PASSWORD }}\" }"
    "signing secret in a second job|$RELEASE_WORKFLOW|{ print } /^  attach:/ { print \"    env:\"; print \"      KEY: \${{ secrets.ANDROID_KEY_PASSWORD }}\" }"
    "signing secret at workflow level|$RELEASE_WORKFLOW|/^jobs:/ { print \"env:\"; print \"  KEY: \${{ secrets.ANDROID_KEY_PASSWORD }}\" } { print }"
    "signing secret inline in a script|$RELEASE_WORKFLOW|{ sub(/ANDROID_KEY_ALIAS: /, \"run: sign --alias \"); print }"
    "pull_request trigger|$RELEASE_WORKFLOW|{ print } /^on:/ { print \"  pull_request:\" }"
    "manual trigger|$RELEASE_WORKFLOW|{ print } /^on:/ { print \"  workflow_dispatch:\" }"
    "any release activity|$RELEASE_WORKFLOW|{ sub(/types: [[]published[]]/, \"types: [published, created]\"); print }"
    "workflow-level permissions|$RELEASE_WORKFLOW|{ sub(/^permissions: [{][}]/, \"permissions: write-all\"); print }"
    "write permission in the secrets job|$RELEASE_WORKFLOW|{ print } /^  build:/ { b = 1 } b && /^      contents: read/ { print \"      packages: write\"; b = 0 }"
    "shell tracing|$RELEASE_WORKFLOW|{ print } /umask 077/ { print \"          set -x\" }"
    "echoed password|$RELEASE_WORKFLOW|{ print } /umask 077/ { print \"          echo \\\"\$ANDROID_KEY_PASSWORD\\\"\" }"
    "whole secrets context|ci.yml|{ print } END { print \"      ALL: \${{ toJSON(secrets) }}\" }"
  )
  local entry name file prog
  for entry in "${cases[@]}"; do
    name="${entry%%|*}"; entry="${entry#*|}"; file="${entry%%|*}"; prog="${entry#*|}"
    fresh
    awk "$prog" ".github/workflows/$file" > "$tmp/w/$file"
    if cmp -s ".github/workflows/$file" "$tmp/w/$file"; then
      printf '  sabotage "%s" changed nothing; fix the self-check\n' "$name"; failed=1
    elif out=$(check "$tmp/w"); then
      printf '  NOT refused: %s\n' "$name"; failed=1
    else
      printf '  refused: %s (%s)\n' "$name" "$(printf '%s\n' "$out" | head -1 | sed 's/^[^ ]*: //')"
    fi
  done
  return "$failed"
}

if [ "${1:-}" = "--selfcheck" ]; then
  selfcheck
else
  check "${1:-.github/workflows}"
fi
