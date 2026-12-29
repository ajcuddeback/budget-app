#!/usr/bin/env bash
# Guards on the GitHub Actions workflows, run by tools/verify.sh in every stage.
#
#   tools/workflow-check.sh [dir]     check the workflows in dir (default .github/workflows)
#   tools/workflow-check.sh --selfcheck
#                                     prove each rule refuses the mistake it exists for
#
# Rules (issue #38, ADR-0048, ADR-0054):
#   1. Every `uses:` names a full 40-character commit SHA, never a tag or a branch.
#   2. No workflow passes the whole secrets context anywhere (`toJSON(secrets)`, `secrets[...]`).
#   3. The Android release-signing secrets (secrets.ANDROID_*) appear only in release-apk.yml,
#      only inside ONE of its jobs, never at workflow level, and only as a step's env mapping
#      (`NAME: ${{ secrets.ANDROID_X }}`), never inline in a script or an argument.
#   4. release-apk.yml runs on a published Release or a manual dispatch and nothing else, starts
#      from `permissions: {}`, and the job holding the secrets is granted no write permission.
#      A dispatch is refused unless its ref is a tag on main with a published Release made by the
#      owner or github-actions[bot] (the three guards are checked by text).
#   5. release-apk.yml never turns on shell tracing, and never echoes a signing variable.
#   6. In release-apk.yml: the signing job alone names `environment: android-release`; no secret
#      is mapped in a workflow-level or job-level `env:`, only in a step's; the signing job deletes
#      the keystore in an `if: always()` step; it has a fail-closed certificate check (apksigner
#      against vars.ANDROID_CERT_SHA256, refusing when that is unset or differs, with no `if:` and
#      no continue-on-error), with the package-id check in the same step, before the APK is handed on; and it uses no cache, which a poisoned
#      entry could feed into a build that holds the key.
#   7. Every actions/checkout, in every workflow, sets `persist-credentials: false`.
#   8. release.yml (tags and publishes on the owner's merge of a VERSION change) runs on a push
#      and nothing else, starts from `permissions: {}`, reads no secret but GITHUB_TOKEN (no
#      personal access token), holds no permission but contents and actions write, never names
#      the android-release environment except in the one API read of its reviewer rule, runs no
#      repository script in a step that holds GH_TOKEN, has exactly one job, runs only for the owner's
#      own push to main that changes VERSION, and refuses to tag unless android-release requires
#      a reviewer (the gate on the signing key, ADR-0054).
#   9. In ci.yml: a job keeps each name branch protection requires (Backend, Frontend, Packaging,
#      Dependency vulnerabilities, UI validation, Mutation testing, Secret scan, CodeQL; Mutation
#      testing is skipped on pull requests and leaves this list when the ruleset drops it). A job that
#      `needs:` others, which is how a sharded suite reports under its required name, runs
#      `if: always()` and fails unless every needed job succeeded (`node tools/ci/shards.mjs
#      require-success` with `NEEDS: ${{ toJSON(needs) }}`, unconditional, never allowed to fail):
#      GitHub counts a skipped required check as passing. And only the jobs that use a secret
#      today, dependencies and secret-scan, read one; no shard does. Every sharded job (a matrix
#      with `shard:`) is in some aggregate's `needs: [...]`, and each aggregate runs its
#      completeness check (`tools/verify.sh <stage> --merge`, `node tools/ci/shards.mjs check`)
#      unconditionally. No pub or npm cache restores from `restore-keys`: only the exact lockfile.
#  10. No workflow interpolates event text someone outside could write into `${{ }}`: every
#      github.event field inside one (outside an `if:`) must be on SAFE_EVENT_FIELDS (numbers, ids,
#      SHAs, the repository's settings), and github.head_ref, a bare github.event or a bracketed
#      one never is. No workflow grants write-all. A workflow on a privileged trigger
#      (PRIVILEGED_TRIGGERS, in any `on:` form) starts from `permissions: {}`, and never checks out
#      code (actions/checkout, git clone/fetch/checkout, gh pr checkout), runs a repository script
#      or runs a build tool, so a pull request's code never runs with its write token. Only
#      pr-gates.yml may hold `statuses: write`, the permission its statuses are made with (#195).
#
# A YAML-aware linter would be stricter; these are text rules on purpose, so the gate needs
# nothing that is not already installed. They rely on the two-space indentation both files use.
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

RELEASE_WORKFLOW=release-apk.yml
TAG_WORKFLOW=release.yml

# Triggers that run with a write token on events anyone can cause, from the default branch's copy.
PRIVILEGED_TRIGGERS='pull_request_target|workflow_run|issue_comment|issues|pull_request_review|pull_request_review_comment|discussion|discussion_comment'
# github.event fields safe to interpolate: numbers, ids, SHAs, the repository's own settings, and
# a release's tag (only someone with write access makes one).
SAFE_EVENT_FIELDS='github[.]event[.](number|action|repository[.][A-Za-z0-9_.]+|release[.]tag_name|[A-Za-z0-9_]+[.](number|id)|([A-Za-z0-9_]+[.])*(sha|head_sha|base_sha|before|after))'

triggers() { # triggers <file>: the names under `on:`, in block, list, flow or scalar form
  awk '
    function names(v) { gsub(/[][,"'\'']/, " ", v); sub(/#.*/, "", v); n = split(v, a, /[[:space:]]+/); for (i = 1; i <= n; i++) if (a[i] != "") print a[i] }
    /^("on"|on|true):/ { inon = 1; v = $0; sub(/^[^:]*:/, "", v); names(v); next }
    inon && /^[^[:space:]#]/ { inon = 0 }
    inon && /^  [A-Za-z_]+:/ { t = $1; sub(/:.*/, "", t); print t }
    inon && /^  -[[:space:]]+[A-Za-z_]+/ { t = $0; sub(/^  -[[:space:]]+/, "", t); names(t) }' "$1"
}

check() { # check <dir>; prints one line per problem, exits 1 if any
  local dir="$1" problems=0 f line report code fields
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
    # 10. event text never interpolated; privileged triggers run nothing of the repository's.
    # Every `${{ }}` outside an `if:` (one `}` may sit inside, as in format('{0}', ...)): each
    # github.event reference must be a field on the allowlist, and github.head_ref is never one.
    while IFS= read -r line; do
      say "$(basename "$f"): interpolates text a pull request's author controls: $line"
    done < <(grep -vE '^[[:space:]]*(#|-?[[:space:]]*if:)' "$f" \
               | grep -oE '[$][{][{]([^}]|[}][^}])*[}][}]' \
               | while IFS= read -r expr; do
                   if grep -qE 'github[.]head_ref|github[.]event[[]|github[.]event([^._A-Za-z0-9]|$)' <<< "$expr"; then
                     printf '%s\n' "$expr"; continue
                   fi
                   fields=$(grep -oE 'github[.]event[.][A-Za-z0-9_.*]+' <<< "$expr")
                   [ -n "$fields" ] && grep -vqxE "$SAFE_EVENT_FIELDS" <<< "$fields" && printf '%s\n' "$expr"
                 done)
    grep -qE '^permissions:[[:space:]]*write-all|^[[:space:]]+permissions:[[:space:]]*write-all' "$f" \
      && say "$(basename "$f"): grants write-all; name each permission a job needs"
    if grep -qxE "$PRIVILEGED_TRIGGERS" <<< "$(triggers "$f")"; then
      grep -qE '^permissions:[[:space:]]*[{][}][[:space:]]*$' "$f" \
        || say "$(basename "$f"): runs on a privileged trigger but workflow-level permissions are not {}"
      code=$(grep -vE '^[[:space:]]*#' "$f")
      grep -qE 'uses:[[:space:]]*actions/checkout@|(^|[^A-Za-z0-9_-])(git[[:space:]]+(clone|fetch|checkout|switch|pull|worktree)|gh[[:space:]]+(pr|repo)[[:space:]]+(checkout|clone))([^A-Za-z0-9_-]|$)' <<< "$code" \
        && say "$(basename "$f"): runs on a privileged trigger and checks out code"
      grep -qE '(^|[[:space:];&|(])([.]/|tools/)[A-Za-z0-9_./-]+[.](sh|mjs|js|py)' <<< "$code" \
        && say "$(basename "$f"): runs on a privileged trigger and runs a repository script"
      grep -qE '(^|[[:space:];&|(])(npm|npx|yarn|pnpm|mvn|mvnw|gradle|gradlew|make|pip3?|flutter|dart|node|python3?|go|cargo|bundle|docker)[[:space:]]' <<< "$code" \
        && say "$(basename "$f"): runs on a privileged trigger and runs a build tool"
    fi
    if [ "$(basename "$f")" != pr-gates.yml ] && grep -qE '^[[:space:]]+statuses:[[:space:]]*write' "$f"; then
      say "$(basename "$f"): grants statuses: write; only pr-gates.yml may"
    fi
  done

  # 7. checkout never leaves the token in .git/config. A step starts at a `- ` list item; a job
  # or top-level key ends one.
  if ! report=$(awk '
    function endstep() { if (co && !pc) { print FILENAME ":" at ": checkout without persist-credentials: false"; found = 1 } co = 0; pc = 0 }
    FNR == 1 { endstep() }
    /^[[:space:]]*#/ { next }
    /^[[:space:]]*- / { endstep(); at = FNR }
    /^[^[:space:]#]/ || /^  [A-Za-z0-9_-]+:[[:space:]]*$/ { endstep() }
    /uses:[[:space:]]*actions\/checkout@/ { co = 1; at = FNR }
    /persist-credentials:[[:space:]]*false/ { pc = 1 }
    END { endstep(); exit found }' "${files[@]}"); then
    while IFS= read -r line; do say "$line"; done <<< "$report"
  fi

  # 9. ci.yml: the required names, aggregates that fail closed, secrets only where they are used.
  local ci="$dir/ci.yml" required
  if [ ! -f "$ci" ]; then
    say "ci.yml is missing"
  else
    for required in Backend Frontend Packaging 'Dependency vulnerabilities' 'UI validation' \
                    'Mutation testing' 'Secret scan' CodeQL; do
      grep -qxF "    name: $required" "$ci" \
        || say "ci.yml: no job named \"$required\"; branch protection requires it by that name"
    done
    # shellcheck disable=SC2016 # literal workflow text
    report=$(awk '
      function endstep() {
        if (s_gate) { gate = 1; if (s_if) gate_if = 1 }
        if (s_full) { full = 1; if (s_if) full_if = 1 }
        if (s_dep && s_rk) print "ci.yml: job " job " restores a dependency cache from restore-keys, a cache made from other lockfiles"
        s_gate = 0; s_full = 0; s_if = 0; s_dep = 0; s_rk = 0
      }
      function endjob() {
        endstep()
        if (job != "" && needs) {
          if (!always) print "ci.yml: job " job " needs other jobs but has no job-level `if: always()`, so it can be skipped, and a skipped required check passes"
          if (!gate || !ctx) print "ci.yml: job " job " needs other jobs but does not check they all succeeded (node tools/ci/shards.mjs require-success, NEEDS: ${{ toJSON(needs) }})"
          if (gate_if) print "ci.yml: job " job " runs its success check only on a condition"
          if (!full) print "ci.yml: job " job " needs other jobs but never checks every test ran (tools/verify.sh <stage> --merge, or node tools/ci/shards.mjs check)"
          if (full_if) print "ci.yml: job " job " runs its completeness check only on a condition"
          if (coe) print "ci.yml: job " job " needs other jobs and lets a step fail (continue-on-error)"
          if (gate) for (n in job_needs) aggregated[n] = 1
        }
        if (job != "" && secret && job != "dependencies" && job != "secret-scan") print "ci.yml: job " job " reads a secret; only dependencies and secret-scan may"
        needs = 0; always = 0; gate = 0; gate_if = 0; full = 0; full_if = 0; ctx = 0; coe = 0; secret = 0
        split("", job_needs)
      }
      /^[[:space:]]*#/ { next }
      /^[^[:space:]]/ { endjob(); top = $1; job = "" }
      top == "jobs:" && /^  [A-Za-z0-9_-]+:[[:space:]]*$/ { endjob(); job = $1; sub(/:$/, "", job) }
      job != "" && /^      - / { endstep() }
      job != "" && /^    needs:/ {
        needs = 1
        if ($0 !~ /[[][^]]*[]]/) { print "ci.yml: job " job " must write needs: as [a, b], so this check can read it"; next }
        list = $0; sub(/^[^[]*[[]/, "", list); sub(/[]].*$/, "", list); gsub(/[[:space:]]/, "", list)
        n = split(list, names, ","); for (i = 1; i <= n; i++) if (names[i] != "") job_needs[names[i]] = 1
      }
      job != "" && /^        shard:/ { sharded[job] = 1 }
      job != "" && /^    if:[[:space:]]*always[(][)][[:space:]]*$/ { always = 1 }
      job != "" && /^        run:[[:space:]]*node tools\/ci\/shards[.]mjs require-success[[:space:]]*$/ { s_gate = 1 }
      job != "" && /^        run:[[:space:]]*(tools\/verify[.]sh [a-z]+ --merge|node tools\/ci\/shards[.]mjs check [a-z-]+ .+)[[:space:]]*$/ { s_full = 1 }
      job != "" && /^        if:/ { s_if = 1 }
      job != "" && /^          path:.*([.]pub-cache|[.]npm)/ { s_dep = 1 }
      job != "" && /^          restore-keys:/ { s_rk = 1 }
      job != "" && /^          NEEDS:[[:space:]]*[$][{][{][[:space:]]*toJSON[(]needs[)][[:space:]]*[}][}][[:space:]]*$/ { ctx = 1 }
      job != "" && /continue-on-error:/ { coe = 1 }
      job != "" && /secrets[.]/ { secret = 1 }
      END {
        endjob()
        for (j in sharded) if (!(j in aggregated)) print "ci.yml: sharded job " j " is in no aggregate job'"'"'s needs, so nothing checks it ran or passed"
      }' "$ci")
    if [ -n "$report" ]; then
      while IFS= read -r line; do say "$line"; done <<< "$report"
    fi
  fi

  local rel="$dir/$RELEASE_WORKFLOW"
  [ -f "$rel" ] || { say "$RELEASE_WORKFLOW is missing"; return 1; }

  # 3b-3d, 4, 5 and 6 in one pass. `job` is the job a line sits in ("" before `jobs:`); a step
  # starts at a `      - ` line, six spaces in.
  if ! report=$(awk '
    function bad(msg) { print FILENAME ":" NR ": " msg; found = 1 }
    function endstep() {
      if (job != "" && s_always && s_rm) delete_ok[job] = 1
      if (job != "" && s_apksigner && s_var && s_unset && s_differs && s_pkgvar && s_pkg && !s_if && !s_coe) cert_at[job] = step
      if (job != "" && s_upload) upload_at[job] = step
      s_always = 0; s_rm = 0; s_apksigner = 0; s_var = 0; s_unset = 0; s_differs = 0; s_pkgvar = 0; s_pkg = 0
      s_if = 0; s_coe = 0; s_upload = 0
    }
    /^[^[:space:]#]/ { endstep(); top = $1; sub(/:.*/, "", top); injobs = (top == "jobs"); job = ""; jobenv = 0 }
    injobs && /^  [A-Za-z0-9_-]+:[[:space:]]*$/ { endstep(); job = $1; sub(/:$/, "", job); step = 0; jobenv = 0 }

    # 4. triggers: the keys directly under `on:`
    top == "on" && /^  [A-Za-z_]+:/ { t = $1; sub(/:.*/, "", t); if (t != "release" && t != "workflow_dispatch") bad("trigger other than release or workflow_dispatch: " t) }
    top == "on" && /types:/ { types = $0 }
    /^on:[[:space:]]*[^[:space:]#]/ { bad("`on:` must be a block naming release and workflow_dispatch only") }
    /^permissions:/ { perms = $0 }

    # Nothing below looks at comments.
    /^[[:space:]]*#/ { next }

    # 6. secrets only in a step env: none in the workflow-level env, none in a job-level env
    top == "env" && /secrets[.]/ { bad("secret mapped in the workflow-level env") }
    job != "" && jobenv && /^    [^ ]/ { jobenv = 0 }
    job != "" && /^    env:/ { jobenv = 1 }
    job != "" && jobenv && /secrets[.]/ { bad("secret mapped in a job-level env: " job) }

    /secrets[.]ANDROID_/ {
      if (job == "") bad("signing secret outside a job")
      else jobs_with[job] = 1
      if ($0 !~ /^[[:space:]]+[A-Z0-9_]+:[[:space:]]+[$][{][{][[:space:]]*secrets[.]ANDROID_[A-Z0-9_]+[[:space:]]*[}][}][[:space:]]*$/)
        bad("signing secret used other than as an env mapping")
    }
    job != "" && /^[[:space:]]+[a-z-]+:[[:space:]]*write/ { writes[job] = 1 }

    # 6. the environment, the keystore delete, the certificate check, no cache
    job != "" && /^    environment:[[:space:]]*android-release[[:space:]]*$/ { env_on[job] = 1 }
    job != "" && /android-release/ { env_ref[job] = 1 }
    job != "" && /actions\/cache|setup-gradle|^[[:space:]]+cache(-[a-z-]+)?:/ { cache_in[job] = 1 }
    job != "" && /^      - / { endstep(); step++ }
    job != "" && /^        if:[[:space:]]*always[(][)][[:space:]]*$/ { s_always = 1 }
    job != "" && /^        if:/ { s_if = 1 }
    job != "" && /^        continue-on-error:/ { s_coe = 1 }
    job != "" && /rm -f "[$]RUNNER_TEMP\/nightjar-release[.]jks"/ { s_rm = 1 }
    job != "" && /apksigner"? verify .*--print-certs/ { s_apksigner = 1 }
    job != "" && /EXPECTED_CERT_SHA256:[[:space:]]*[$][{][{][[:space:]]*vars[.]ANDROID_CERT_SHA256[[:space:]]*[}][}]/ { s_var = 1 }
    job != "" && /if [[] -z "[$]expected" []]; then/ { s_unset = 1 }
    job != "" && /if [[] "[$]actual" != "[$]expected" []]; then/ { s_differs = 1 }
    # The package check (ADR-0091) sits in the same step: an APK with another id must not ship.
    job != "" && /^          EXPECTED_PACKAGE:[[:space:]]*app[.]nightjar[.]night_jar[[:space:]]*$/ { s_pkgvar = 1 }
    job != "" && /if ! printf \047%s\047 "[$]badging" [|] grep -qF "package: name=\047[$]EXPECTED_PACKAGE\047 "; then/ { s_pkg = 1 }
    job != "" && /uses:[[:space:]]*actions\/upload-artifact@/ { s_upload = 1 }

    # 5. tracing and echoes
    /set[[:space:]]+-[a-wyz]*x|set[[:space:]]+-o[[:space:]]+xtrace|ACTIONS_STEP_DEBUG|ACTIONS_RUNNER_DEBUG/ { bad("shell tracing or step debug turned on") }
    /echo[[:space:]].*[$][{]?ANDROID_(KEYSTORE_BASE64|KEYSTORE_PASSWORD|KEY_PASSWORD|KEY_ALIAS)/ { bad("echoes a signing variable") }
    /printf[[:space:]].*[$][{]?ANDROID_(KEYSTORE_BASE64|KEYSTORE_PASSWORD|KEY_PASSWORD|KEY_ALIAS)/ && $0 !~ /[|][[:space:]]*base64[[:space:]]+--decode/ { bad("prints a signing variable") }

    END {
      endstep()
      n = 0; for (j in jobs_with) { n++; holder = j }
      if (n != 1) bad("signing secrets must be in exactly one job, found " n)
      if (n == 1) {
        if (holder in writes) bad("the job holding the signing secrets has a write permission: " holder)
        if (!(holder in env_on)) bad("the signing job must name environment: android-release")
        if (!(holder in delete_ok)) bad("the signing job has no if: always() step deleting the keystore")
        if (!(holder in cert_at)) bad("the signing job has no fail-closed certificate check")
        else if (!(holder in upload_at) || cert_at[holder] > upload_at[holder]) bad("the certificate check must come before the APK is handed on")
        if (holder in cache_in) bad("the signing job uses a cache")
      }
      for (j in env_ref) if (j != holder) bad("android-release named by a job that is not the signing job: " j)
      if (types !~ /types:[[:space:]]*[[][[:space:]]*published[[:space:]]*[]]/) bad("release trigger must be types: [published]")
      if (perms !~ /^permissions:[[:space:]]*[{][}][[:space:]]*$/) bad("workflow-level permissions must be {}")
      exit found
    }' "$rel"); then
    while IFS= read -r line; do say "$line"; done <<< "$report"
  fi

  # A dispatch builds only for a tag on main whose Release the owner or the Actions bot made.
  local live
  live=$(grep -vE '^[[:space:]]*#' "$rel")
  # shellcheck disable=SC2016 # the guards are literal text to find, not expansions
  for guard in 'REF_TYPE" != "tag"' 'releases/tags/$TAG' 'merge-base --is-ancestor "$GITHUB_SHA" origin/main' 'rel_author" != "$GITHUB_REPOSITORY_OWNER"' 'TRIGGERING_ACTOR" != "$OWNER"' 'who" != "github-actions[bot]"'; do
    grep -qF -- "$guard" <<< "$live" || say "$RELEASE_WORKFLOW: no check for a dispatch: $guard"
  done

  # 8. the workflow that tags and publishes
  local tag="$dir/$TAG_WORKFLOW" keys
  if [ ! -f "$tag" ]; then
    say "$TAG_WORKFLOW is missing"
  else
    live=$(grep -vE '^[[:space:]]*#' "$tag")
    keys=$(awk '/^[^[:space:]#]/ { top = $1 } top == "on:" && /^  [A-Za-z_]+:/ { printf "%s ", $1 }' <<< "$live")
    [ "$keys" = "push: " ] || say "$TAG_WORKFLOW: trigger other than push: ${keys:-none}"
    grep -qE '^permissions:[[:space:]]*[{][}][[:space:]]*$' <<< "$live" || say "$TAG_WORKFLOW: workflow-level permissions must be {}"
    while IFS= read -r line; do
      say "$TAG_WORKFLOW: reads $line; only secrets.GITHUB_TOKEN is allowed"
    done < <(grep -oE 'secrets[.][A-Za-z0-9_]+' <<< "$live" | grep -vx 'secrets[.]GITHUB_TOKEN' | sort -u)
    while IFS= read -r line; do
      say "$TAG_WORKFLOW: grants $line; only contents and actions write are allowed"
    done < <(grep -oE '^[[:space:]]+[a-z-]+:[[:space:]]*write' <<< "$live" | tr -d ' ' | grep -vxE 'contents:write|actions:write')
    # shellcheck disable=SC2016,SC1003 # literal workflow text, backslash included
    local pinned='          if ! reviewers=$(gh api "repos/$GITHUB_REPOSITORY/environments/android-release" \'
    # The environment is named once, in the API read that checks its reviewer rule; a job that
    # named it (in any YAML form) would be a second signing job.
    while IFS= read -r line; do
      say "$TAG_WORKFLOW: names the android-release environment: ${line#"${line%%[![:space:]]*}"}"
    done < <(grep -F 'android-release' <<< "$live" | grep -vxF -- "$pinned")
    # The step that runs the repository's own scripts holds no token.
    while IFS= read -r line; do
      say "$TAG_WORKFLOW: $line"
    done < <(awk '
      function endstep() { if (tok && scr) print "a step that runs a tools/ script has GH_TOKEN (step at line " at ")"; tok = 0; scr = 0 }
      /^      - / { endstep(); at = NR }
      /GH_TOKEN/ { tok = 1 }
      /tools\/[a-z-]+[.]sh/ { scr = 1 }
      END { endstep() }' <<< "$live")
    # One job, running only for the owner's own push in this repository, to main, on VERSION.
    [ "$(awk '/^[^[:space:]#]/ { top = $1 } top == "jobs:" && /^  [A-Za-z0-9_-]+:[[:space:]]*$/ { n++ } END { print n + 0 }' <<< "$live")" -eq 1 ] \
      || say "$TAG_WORKFLOW: must have exactly one job"
    grep -qxF "    if: github.repository == 'ajcuddeback/budget-app' && github.actor == github.repository_owner && github.triggering_actor == github.repository_owner" <<< "$live" \
      || say "$TAG_WORKFLOW: the job must run only for the owner in ajcuddeback/budget-app"
    grep -qxF '    branches: [main]' <<< "$live" || say "$TAG_WORKFLOW: push must be limited to branches: [main]"
    grep -qxF '    paths: [VERSION]' <<< "$live" || say "$TAG_WORKFLOW: push must be limited to paths: [VERSION]"
    # The gate on the signing key: no tag unless the environment requires a reviewer.
    grep -qF 'select(.type == "required_reviewers")' <<< "$live" \
      || say "$TAG_WORKFLOW: does not check for a required reviewer on android-release"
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

  # Each sabotage is "name|file|what the refusal must say|awk program", run over one file. The
  # check must refuse every one for the reason given, so no case passes by tripping another rule.
  local -a cases=(
    "unpinned action|ci.yml|not pinned|{ if (!d && /actions\/checkout@/) { sub(/@[0-9a-f]+/, \"@v5\"); d = 1 } print }"
    "signing secret in ci.yml|ci.yml|only $RELEASE_WORKFLOW may|{ print } END { print \"      KEY: \${{ secrets.ANDROID_KEY_PASSWORD }}\" }"
    "signing secret in a second job|$RELEASE_WORKFLOW|exactly one job|{ print } /^    steps:/ && a { print \"      - env:\"; print \"          KEY: \${{ secrets.ANDROID_KEY_PASSWORD }}\"; a = 0 } /^  attach:/ { a = 1 }"
    "signing secret at workflow level|$RELEASE_WORKFLOW|workflow-level env|/^jobs:/ { print \"  KEY: \${{ secrets.ANDROID_KEY_PASSWORD }}\" } { print }"
    "secret in a job-level env|$RELEASE_WORKFLOW|job-level env|/^    outputs:/ { print \"    env:\"; print \"      KEY: \${{ secrets.ANDROID_KEY_PASSWORD }}\" } { print }"
    "signing secret inline in a script|$RELEASE_WORKFLOW|other than as an env mapping|{ sub(/ANDROID_KEY_ALIAS: /, \"run: sign --alias \"); print }"
    "pull_request trigger|$RELEASE_WORKFLOW|trigger other than release|{ print } /^on:/ { print \"  pull_request:\" }"
    "push trigger|$RELEASE_WORKFLOW|trigger other than release|{ print } /^on:/ { print \"  push:\" }"
    "any release activity|$RELEASE_WORKFLOW|types: [published]|{ sub(/types: [[]published[]]/, \"types: [published, created]\"); print }"
    "workflow-level permissions|$RELEASE_WORKFLOW|must be {}|{ sub(/^permissions: [{][}]/, \"permissions: write-all\"); print }"
    "write permission in the secrets job|$RELEASE_WORKFLOW|write permission|{ print } /^  build:/ { b = 1 } b && /^      contents: read/ { print \"      packages: write\"; b = 0 }"
    "shell tracing|$RELEASE_WORKFLOW|shell tracing|{ print } /umask 077/ { print \"          set -x\" }"
    "echoed password|$RELEASE_WORKFLOW|echoes a signing variable|{ print } /umask 077/ { print \"          echo \\\"\$ANDROID_KEY_PASSWORD\\\"\" }"
    "whole secrets context|ci.yml|whole secrets context|{ print } END { print \"      ALL: \${{ toJSON(secrets) }}\" }"
    "no environment on the signing job|$RELEASE_WORKFLOW|must name environment|!/^    environment: android-release/ { print }"
    "environment on another job|$RELEASE_WORKFLOW|not the signing job: attach|{ print } /^  attach:/ { print \"    environment: android-release\" }"
    "keystore delete not always|$RELEASE_WORKFLOW|deleting the keystore|!/^        if: always[(][)]/ { print }"
    "keystore delete removed|$RELEASE_WORKFLOW|deleting the keystore|{ sub(/rm -f \"[\$]RUNNER_TEMP\/nightjar-release[.]jks\"/, \"true\"); print }"
    "checkout keeps credentials|$RELEASE_WORKFLOW|persist-credentials|{ sub(/persist-credentials: false/, \"persist-credentials: true\"); print }"
    "a ci.yml checkout keeps credentials|ci.yml|persist-credentials|{ if (!d && /^ +persist-credentials: false/) { d = 1; next } print }"
    "certificate check passes when unset|$RELEASE_WORKFLOW|fail-closed certificate check|{ sub(/if [[] -z \"[\$]expected\" []]; then/, \"if false; then\"); print }"
    "certificate check may fail|$RELEASE_WORKFLOW|fail-closed certificate check|{ print } /name: Verify the signature, certificate and version/ { print \"        continue-on-error: true\" }"
    "package check removed|$RELEASE_WORKFLOW|fail-closed certificate check|{ sub(/grep -qF \"package: name=/, \"grep -q \\\"package: name=\"); print }"
    "package check on another id|$RELEASE_WORKFLOW|fail-closed certificate check|{ sub(/EXPECTED_PACKAGE: app[.]nightjar[.]night_jar/, \"EXPECTED_PACKAGE: app.other\"); print }"
    "certificate check skippable|$RELEASE_WORKFLOW|fail-closed certificate check|{ print } /name: Verify the signature, certificate and version/ { print \"        if: vars.ANDROID_CERT_SHA256 != ''\" }"
    "certificate check after the hand-off|$RELEASE_WORKFLOW|before the APK is handed on|/^      - name: Verify the signature/ { hold = 1 } /^      - uses: actions\/upload-artifact/ && hold { up = 1 } hold && !up { buf = buf \$0 \"\\n\"; next } { print } up && /if-no-files-found/ { printf \"%s\", buf; up = 0; hold = 0 }"
    "cache in the signing job|$RELEASE_WORKFLOW|uses a cache|{ print } /^          distribution: temurin/ { print \"          cache: gradle\" }"
    "cache action in the signing job|$RELEASE_WORKFLOW|uses a cache|/^      - name: Dependencies, from the lockfile only/ { print \"      - uses: actions/cache@0057852bfaa89a56745cba8c7296529d2fc39830 # v4.3.0\"; print \"        with:\"; print \"          path: ~/.gradle\"; print \"          key: gradle\" } { print }"
    "fork-event trigger|$RELEASE_WORKFLOW|trigger other than release|{ print } /^on:/ { print \"  pull_request_target:\" }"
    "dispatch allowed on a branch|$RELEASE_WORKFLOW|no check for a dispatch: REF_TYPE|{ sub(/REF_TYPE/, \"REF_KIND\"); print }"
    "dispatch without the Release lookup|$RELEASE_WORKFLOW|no check for a dispatch: releases/tags|{ sub(/releases\/tags\/[\$]TAG/, \"releases/latest\"); print }"
    "dispatch without the main check|$RELEASE_WORKFLOW|no check for a dispatch: merge-base|{ sub(/merge-base --is-ancestor/, \"merge-base --is-descendant\"); print }"
    "tagger on a pull request|$TAG_WORKFLOW|trigger other than push|{ print } /^on:/ { print \"  pull_request:\" }"
    "tagger on a dispatch|$TAG_WORKFLOW|trigger other than push|{ print } /^on:/ { print \"  workflow_dispatch:\" }"
    "tagger with workflow-level permissions|$TAG_WORKFLOW|must be {}|{ sub(/^permissions: [{][}]/, \"permissions: write-all\"); print }"
    "tagger with a personal access token|$TAG_WORKFLOW|only secrets.GITHUB_TOKEN|{ sub(/secrets[.]GITHUB_TOKEN/, \"secrets.RELEASE_PAT\"); print }"
    "tagger with another write|$TAG_WORKFLOW|only contents and actions write|{ print } /^      actions: write/ { print \"      packages: write\" }"
    "tagger beside the signing environment (mapping form)|$TAG_WORKFLOW|names the android-release environment|{ print } /^    timeout-minutes/ { print \"    environment:\"; print \"      name: android-release\" }"
    "tagger runs a script with a token|$TAG_WORKFLOW|has GH_TOKEN|{ print } /id: plan/ { print \"        env:\"; print \"          GH_TOKEN: x\" }"
    "tagger beside the signing environment|$TAG_WORKFLOW|android-release environment|{ print } /^    timeout-minutes/ { print \"    environment: android-release\" }"
    "tagger for anyone|$TAG_WORKFLOW|only for the owner|{ sub(/ && github.actor == github.repository_owner/, \"\"); print }"
    "tagger for a re-runner|$TAG_WORKFLOW|only for the owner|{ sub(/ && github.triggering_actor == github.repository_owner/, \"\"); print }"
    "tagger if not at job indentation|$TAG_WORKFLOW|only for the owner|{ sub(/^    if:/, \"      if:\"); print }"
    "tagger with a second job|$TAG_WORKFLOW|exactly one job|{ print } END { print \"  extra:\"; print \"    runs-on: ubuntu-24.04\" }"
    "tagger on any branch|$TAG_WORKFLOW|branches: [main]|!/^    branches: [[]main[]]/ { print }"
    "tagger on any path|$TAG_WORKFLOW|paths: [VERSION]|!/^    paths: [[]VERSION[]]/ { print }"
    "tagger without the reviewer check|$TAG_WORKFLOW|required reviewer|{ sub(/required_reviewers/, \"anything\"); print }"
    "dispatch without the Release author check|$RELEASE_WORKFLOW|no check for a dispatch: rel_author|{ sub(/rel_author/, \"rel_who\"); print }"
    "dispatch without the re-runner check|$RELEASE_WORKFLOW|no check for a dispatch: TRIGGERING_ACTOR|{ sub(/TRIGGERING_ACTOR/, \"TRIG_ACTOR\"); print }"
    "a required job renamed|ci.yml|no job named \"UI validation\"|{ sub(/^    name: UI validation\$/, \"    name: UI\"); print }"
    "an aggregate that can be skipped|ci.yml|no job-level \`if: always()\`|{ if (!d && /^    if: always[(][)]/) { d = 1; next } print }"
    "an aggregate that never checks its shards|ci.yml|does not check they all succeeded|{ if (!d && /require-success/) { sub(/require-success/, \"list backend-it\"); d = 1 } print }"
    "an aggregate whose check may fail|ci.yml|lets a step fail|{ print } !d && /require-success/ { print \"        continue-on-error: true\"; d = 1 }"
    "an aggregate whose check is conditional|ci.yml|only on a condition|{ print } !d && /require-success/ { print \"        if: github.event_name == 'push'\"; d = 1 }"
    "a secret in a shard|ci.yml|reads a secret; only dependencies|{ print } !d && /^          SHARD: / { print \"          NVD_API_KEY: \${{ secrets.NVD_API_KEY }}\"; d = 1 }"
    "a sharded job no aggregate needs|ci.yml|sharded job backend-it is in no aggregate|{ sub(/^    needs: [[]backend-checks, backend-it[]]/, \"    needs: [backend-checks]\"); print }"
    "an aggregate that never checks completeness|ci.yml|never checks every test ran|{ sub(/^        run: tools\/verify.sh backend --merge/, \"        run: true\"); print }"
    "an aggregate whose completeness check is conditional|ci.yml|completeness check only on a condition|{ print } /^        run: node tools\/ci\/shards.mjs check ui/ { print \"        if: github.event_name == 'push'\" }"
    "a pub cache from restore-keys|ci.yml|restores a dependency cache from restore-keys|{ print } !d && /^          key: pub-/ { print \"          restore-keys: pub-\"; d = 1 }"
    "a pull request title in a script|pr-gates.yml|interpolates text a pull request's author controls|{ print } !d && /^          PR_NUMBER: / { print \"          TITLE: \${{ github.event.pull_request.title }}\"; d = 1 }"
    "a branch name in a script|ci.yml|interpolates text a pull request's author controls|{ print } !d && /^          SHARD: / { print \"          BRANCH: \${{ github.head_ref }}\"; d = 1 }"
    "a checkout on pull_request_target|pr-gates.yml|privileged trigger and checks out code|{ print } !d && /^    steps:/ { print \"      - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1\"; print \"        with:\"; print \"          persist-credentials: false\"; d = 1 }"
    "a repository script on pull_request_target|pr-gates.yml|privileged trigger and runs a repository script|{ print } !d && /^          set -euo pipefail/ { print \"          tools/verify.sh changed\"; d = 1 }"
    "pr-gates with workflow permissions|pr-gates.yml|workflow-level permissions are not {}|{ sub(/^permissions: [{][}]/, \"permissions: write-all\"); print }"
    "statuses write in ci.yml|ci.yml|only pr-gates.yml may|{ print } !d && /^      contents: read/ { print \"      statuses: write\"; d = 1 }"
    "pull_request_target in flow form, with a checkout|watchdog.yml|privileged trigger and checks out code|/^on:/ { print \"on: [pull_request_target]\"; skip = 1; next } skip && /^[^ ]/ { skip = 0 } skip { next } { print } /^    steps:/ { print \"      - uses: actions/checkout@3d3c42e5aac5ba805825da76410c181273ba90b1 # v7.0.1\"; print \"        with:\"; print \"          persist-credentials: false\" }"
    "issue_comment fetching the pull request's head|watchdog.yml|privileged trigger and checks out code|/^on:/ { print \"on:\"; print \"  issue_comment:\"; print \"    types: [created]\"; skip = 1; next } skip && /^[^ ]/ { skip = 0 } skip { next } { print } /^    steps:/ { print \"      - run: git fetch origin refs/pull/1/head && git checkout FETCH_HEAD\" }"
    "a title through format()|pr-gates.yml|interpolates text a pull request's author controls|{ print } !d && /^          PR_NUMBER: / { print \"          TITLE: \${{ format('{0}', github.event.pull_request.title) }}\"; d = 1 }"
    "the whole pull request through toJSON|pr-gates.yml|interpolates text a pull request's author controls|{ print } !d && /^          PR_NUMBER: / { print \"          EVENT: \${{ toJSON(github.event.pull_request) }}\"; d = 1 }"
    "label names through labels.*.name|pr-gates.yml|interpolates text a pull request's author controls|{ print } !d && /^          PR_NUMBER: / { print \"          LABELS: \${{ join(github.event.pull_request.labels.*.name, ' ') }}\"; d = 1 }"
    "the head label|pr-gates.yml|interpolates text a pull request's author controls|{ print } !d && /^          PR_NUMBER: / { print \"          WHO: \${{ github.event.pull_request.head.label }}\"; d = 1 }"
    "a commit author's name|ci.yml|interpolates text a pull request's author controls|{ print } !d && /^          SHARD: / { print \"          AUTHOR: \${{ github.event.head_commit.author.name }}\"; d = 1 }"
    "write-all on pull_request|ci.yml|grants write-all|/^permissions:\$/ && !d { print \"permissions: write-all\"; getline; d = 1; next } { print }"
  )
  local entry name file expect prog
  for entry in "${cases[@]}"; do
    name="${entry%%|*}"; entry="${entry#*|}"; file="${entry%%|*}"; entry="${entry#*|}"
    expect="${entry%%|*}"; prog="${entry#*|}"
    fresh
    awk "$prog" ".github/workflows/$file" > "$tmp/w/$file"
    if cmp -s ".github/workflows/$file" "$tmp/w/$file"; then
      printf '  sabotage "%s" changed nothing; fix the self-check\n' "$name"; failed=1
    elif out=$(check "$tmp/w"); then
      printf '  NOT refused: %s\n' "$name"; failed=1
    elif ! printf '%s\n' "$out" | grep -qF -- "$expect"; then
      printf '  refused for the wrong reason: %s (wanted "%s"; got: %s)\n' \
        "$name" "$expect" "$(printf '%s' "$out" | tr '\n' ';')"; failed=1
    else
      printf '  refused: %s (%s)\n' "$name" "$(printf '%s\n' "$out" | grep -F -- "$expect" | head -1 | sed 's/^[^ ]*: //')"
    fi
  done
  return "$failed"
}

if [ "${1:-}" = "--selfcheck" ]; then
  selfcheck
else
  check "${1:-.github/workflows}"
fi
