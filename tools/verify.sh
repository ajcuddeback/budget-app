#!/usr/bin/env bash
# The gate. If this does not pass, the work is not done.
# Usage: tools/verify.sh [all|backend|frontend|mobile|packaging|mutation|changed] [options]
#
#   all (default)  everything fast enough to run on every change
#   mutation       mutation testing — SLOW, opt-in, not part of `all` (ADR-0024)
#   changed        a FAST INNER LOOP, NOT the gate: only the tests the diff from origin/main
#                  (or from --base REF) touches, as tools/changed.sh works them out (it prints
#                  what and why), plus the cheap guards. It can miss a test a change breaks; CI
#                  runs everything on every pull request, and `all` is still what "done" means.
#
# For CI's sharded jobs, a backend or mobile stage can be split (docs/guides/testing-style.md):
#   --part checks   the stage without its slow suite: backend format, compile, unit and
#                   architecture tests, SpotBugs, PMD; mobile everything but `flutter test`
#   --part tests    the slow suite alone: backend integration tests, mobile `flutter test` with
#                   coverage. No coverage floor: it applies to the union of the shards
#   --shard I/N     with --part tests, shard I of N only (tools/ci/shards.mjs)
#   --merge         over the shards' outputs: the guard that every test ran exactly once, then
#                   the coverage floor on the merged data
# Without them a stage runs whole, exactly as before. A laptop never needs them.
set -uo pipefail
cd "$(dirname "$0")/.."

usage() { sed -n '2,20p' "$0" | sed 's/^# \{0,1\}//' >&2; exit 2; }

TARGET="${1:-all}"
[ $# -gt 0 ] && shift
case "$TARGET" in
  all|backend|frontend|mobile|packaging|mutation|changed) ;;
  *) echo "unknown stage: $TARGET" >&2; usage ;;
esac
PART=""; SHARD=""; MERGE=0; BASE=""
while [ $# -gt 0 ]; do
  case "$1" in
    --base)  [ $# -ge 2 ] && [ "$TARGET" = changed ] || usage; BASE="$2"; shift 2 ;;
    --part)  [ $# -ge 2 ] || usage; PART="$2"; shift 2 ;;
    --shard) [ $# -ge 2 ] || usage; SHARD="$2"; shift 2 ;;
    --merge) MERGE=1; shift ;;
    *) echo "unknown option: $1" >&2; usage ;;
  esac
done
case "$PART" in ""|checks|tests) ;; *) echo "--part is checks or tests, not '$PART'" >&2; usage ;; esac
if [ -n "$PART$SHARD" ] || [ "$MERGE" -eq 1 ]; then
  [ "$TARGET" = backend ] || [ "$TARGET" = mobile ] || { echo "--part, --shard and --merge split the backend or mobile stage only" >&2; usage; }
fi
[ -z "$SHARD" ] || [ "$PART" = tests ] || { echo "--shard needs --part tests" >&2; usage; }
[ "$MERGE" -eq 0 ] || [ -z "$PART" ] || { echo "--merge runs alone, without --part" >&2; usage; }
if [ -n "$SHARD" ]; then
  [[ "$SHARD" =~ ^([1-9][0-9]*)/([1-9][0-9]*)$ ]] && [ "${BASH_REMATCH[1]}" -le "${BASH_REMATCH[2]}" ] \
    || { echo "--shard needs I/N with 1 <= I <= N, got '$SHARD'" >&2; usage; }
fi
# Each run keeps its own step output: two runs on one machine must not show each other's logs.
OUT=$(mktemp "${TMPDIR:-/tmp}/verify-out.XXXXXX")
trap 'rm -f "$OUT"' EXIT
FAILED=0
SKIPPED=()

pass() { printf '  \033[32m✓\033[0m %s\n' "$1"; }
fail() { printf '  \033[31m✗\033[0m %s\n' "$1"; FAILED=1; }

# Two kinds of "did not run", deliberately distinguished.
#
# skip()    — legitimately absent: a stack that has not been built yet. Benign everywhere.
# missing() — SHOULD have been available and was not (Docker, installed deps). Locally this is a
#             warning so you can still get partial signal; in CI it is a FAILURE, because a
#             silent skip is exactly how integration tests stop running and nobody notices.
#             "A skip is not a pass" was printed advice until this existed; now it is enforced.
skip() { printf '  \033[33m-\033[0m %s (skipped: %s)\n' "$1" "$2"; SKIPPED+=("$1"); }
missing() {
  if [ -n "${CI:-}" ]; then
    fail "$1 — REQUIRED in CI but unavailable: $2"
  else
    printf '  \033[33m!\033[0m %s (unavailable: %s) — this would FAIL in CI\n' "$1" "$2"
    SKIPPED+=("$1")
  fi
}
section() { printf '\n\033[1m%s\033[0m\n' "$1"; }

run() { # run <label> <command...>
  local label="$1"; shift
  if "$@" >"$OUT" 2>&1; then pass "$label"
  else
    fail "$label"
    # The last 40 lines of a long suite are whatever finished last, not what failed: CI's first
    # Mobile run printed "1136 tests passed, 1 failed" under 40 lines of passing goldens. Under
    # GitHub Actions, `flutter test` and `dart test` use the github reporter, which wraps each
    # failure in a `::group::❌ <test name> (failed)` block. Print those blocks first.
    awk '/^::group::❌/ { p = 1 } p { print } /^::endgroup::/ { p = 0 }' "$OUT" \
      | head -200 | sed 's/^/      /'
    sed 's/^/      /' "$OUT" | tail -40
  fi
}

# Which stages run: "" not at all, "full" whole, "changed" only what the diff touches.
BACKEND=""; FRONTEND=""; MOBILE=""; PACKAGING=""
case "$TARGET" in
  all)       BACKEND=full; FRONTEND=full; MOBILE=full; PACKAGING=full ;;
  backend)   BACKEND=full ;;
  frontend)  FRONTEND=full ;;
  mobile)    MOBILE=full ;;
  packaging) PACKAGING=full ;;
esac
CHANGED_ITS=(); CHANGED_DART=(); AUDIT=0; HARNESS=0
if [ "$TARGET" = "changed" ]; then
  section "Selected from the diff against ${BASE:-origin/main} (tools/changed.sh) — a fast inner loop, not the gate"
  if ! selection=$(tools/changed.sh ${BASE:+--base "$BASE"}); then
    fail "work out what changed (tools/changed.sh)"; selection=""
  fi
  while IFS=$'\t' read -r what value why; do
    [ -n "$what" ] || continue
    printf '      %-9s %-58s %s\n' "$what" "$value" "$why"
    case "$what" in
      backend)   if [ "$value" = full ]; then BACKEND=full; else BACKEND="${BACKEND:-changed}"; fi ;;
      it)        CHANGED_ITS+=("$value") ;;
      mobile)    if [ "$value" = full ]; then MOBILE=full; else MOBILE="${MOBILE:-changed}"; fi ;;
      dart)      CHANGED_DART+=("$value") ;;
      frontend)  FRONTEND="${FRONTEND:-changed}" ;;
      audit)     AUDIT=1 ;;
      harness)   HARNESS=1 ;;
      packaging) PACKAGING=full ;;
    esac
  done <<< "$selection"
  [ -n "$selection" ] || printf '      nothing has changed since %s\n' "${BASE:-origin/main}"
fi

section "Repository hygiene"
if git ls-files | grep -qE '(^|/)\.env$|\.pem$|\.p12$|\.jks$|\.keystore$|\.(jks|keystore)\.b64$|(^|/)key\.properties$|(^|/)id_rsa'; then
  fail "no secret-shaped files tracked in git"
else
  pass "no secret-shaped files tracked in git"
fi

if git grep -nIE '(password|secret|api[_-]?key|access[_-]?token)[[:space:]]*[:=][[:space:]]*["'"'"'][^"'"'"']{8,}["'"'"']' \
     -- ':!docs' ':!.claude' ':!.agents' 2>/dev/null \
   | grep -vE '\$\{|process\.env|System\.getenv|example|EXAMPLE|changeme|placeholder' | grep -q .; then
  fail "no hardcoded credentials in tracked source"
else
  pass "no hardcoded credentials in tracked source"
fi

# A Claude Design export ships the design project's uploaded attachments next to the canvas, and
# what people upload to a budgeting design project is their own budget. .gitignore covers the
# usual shapes; this catches a `git add -f`, an unusual extension, or a file that was already
# tracked before the rule existed. Publishing the maintainer's finances would contradict the
# product's entire premise (ADR-0016), and git history does not forget. See design/README.md.
if git ls-files -- design | grep -vE '(^|/)_ds/' \
   | grep -qiE '\.(xlsx?|csv|tsv|ofx|qfx|qif|numbers|json)$|(^|/)uploads/'; then
  fail "no financial-data files tracked under design/"
else
  pass "no financial-data files tracked under design/"
fi

# A font CDN is a mandatory internet dependency and an IP leak to a third party on every page
# load (non-negotiable #9). Fonts are vendored in design/fonts/. design/canvas/ is exempt: it is
# a verbatim Claude Design export we preserve as-is, and a re-export would reintroduce the link
# there — this check is what stops it spreading into our own code.
if git grep -nI -E 'fonts\.(googleapis|gstatic)\.com|use\.typekit|fonts\.bunny\.net' \
     -- ':!design/canvas' ':!*.md' ':!tools/verify.sh' 2>/dev/null | grep -q .; then
  fail "no webfont CDN references outside design/canvas/"
else
  pass "no webfont CDN references outside design/canvas/"
fi

# Nothing that builds Nightjar Budget reports usage anywhere (ADR-0016): every script here that runs
# flutter or dart turns their analytics off, and the Angular CLI's is off in angular.json. CI sets
# the same in its workflows' env.
quiet_tools=$(git grep -lE '^[^#]*\b(flutter|dart) (test|run|pub|analyze|format|build|gen-l10n|--)' \
  -- 'tools/*.sh' 'tools/**/*.sh' | while read -r script; do
    grep -q 'FLUTTER_SUPPRESS_ANALYTICS=true' "$script" && grep -q 'DART_SUPPRESS_ANALYTICS=true' "$script" \
      || echo "$script"
  done)
if [ -n "$quiet_tools" ] || ! node -e 'process.exit(require("./frontend/angular.json").cli.analytics === false ? 0 : 1)'; then
  fail "no build tool reports usage (${quiet_tools:-angular.json cli.analytics})"
else
  pass "no build tool reports usage"
fi

# A test's "today" is read when the test runs, never once when its class loads: a suite that ran
# across midnight UTC kept yesterday while the server moved on, and ten tests failed (#187).
if git grep -nIE 'static final [A-Za-z<>, ]+ [A-Z_]+ = .*\.now\(' -- 'backend/src/test/java' \
     2>/dev/null | grep -q .; then
  fail "no test fixes the date when its class loads"
else
  pass "no test fixes the date when its class loads"
fi

# The workflows: every action pinned to a commit, and the Android release-signing secrets only in
# release-apk.yml's one job, only on a published Release (issue #38, ADR-0048). The self-check
# proves each rule refuses the mistake it is for.
run "workflows: actions pinned, signing secrets in one release-only job" tools/workflow-check.sh
run "workflow rules refuse each sabotage (tools/workflow-check.sh --selfcheck)" tools/workflow-check.sh --selfcheck

# A merged migration never changes or disappears (non-negotiables 4 and 11): every migration
# against its line in the grow-only record backend/src/main/resources/db/migration-versions.txt.
run "merged migrations unchanged and recorded (tools/migration-check.sh)" tools/migration-check.sh
run "the migration record refuses an edit or a deletion (tools/migration-check.sh --selfcheck)" tools/migration-check.sh --selfcheck

# The wording rule (design/README.md, "Copy"): no on-screen string over 90 characters unless it is a
# `.help` text behind an ⓘ toggle, or on the commented allowlist in tools/copy-check.mjs.
run "copy rule: no on-screen string over 90 characters (tools/copy-check.sh)" tools/copy-check.sh
run "copy rule refuses a long string (tools/copy-check.sh --selfcheck)" tools/copy-check.sh --selfcheck

# Components read colour roles, never a ramp step: a ramp is right in one theme only
# (design/README.md, "Direction A tokens"). Web CSS and the phone's RampTokens both.
run "tokens: no component reads a ramp (tools/token-roles-check.sh)" tools/token-roles-check.sh
run "ramp rule refuses a ramp read (tools/token-roles-check.sh --selfcheck)" tools/token-roles-check.sh --selfcheck

# CI splits the slow suites across runners, and its aggregate jobs fail unless the pieces add back
# up to the whole (tools/ci/shards.mjs). `verify.sh changed` picks tests from paths
# (tools/changed.sh). Each self-check proves the rule refuses the mistake it exists for.
run "every test lands in exactly one shard, and the guard refuses a lost one (tools/ci/shards.mjs --selfcheck)" \
  node tools/ci/shards.mjs --selfcheck
run "changed paths map to the tests they touch (tools/changed.sh --selfcheck)" tools/changed.sh --selfcheck

# The icons and the mascot each client draws are copies of design/icons and design/mascot, made by
# tools/icons.mjs: the web's typed module and the phone's assets and enum (design/README.md).
run "icons: both clients draw the design's current files (tools/icons.mjs --check)" node tools/icons.mjs --check

# A dev server a UI run starts is stopped with its whole process group, so it frees the port and
# the caller's lock (tools/dev-server.sh; a leaked one served another worktree's build, 2026-12-24).
run "a UI run's dev server frees its port when stopped (tools/dev-server.sh --selfcheck)" tools/dev-server.sh --selfcheck

# .gitleaks.toml's exception merges with gitleaks' default rule and stays narrow (#109). CI runs
# this with the pinned gitleaks; here it runs when gitleaks is installed.
if command -v gitleaks >/dev/null; then
  run "the secret scan's one exception is narrow (tools/gitleaks-check.sh --selfcheck)" tools/gitleaks-check.sh --selfcheck
else
  skip "secret scan config self-check (tools/gitleaks-check.sh --selfcheck)" "gitleaks is not installed here; CI runs it"
fi

# The release build runs with the signing key on disk, so every Gradle artifact is hash-checked
# (ADR-0048). Gradle verifies, strictly, whenever this file exists; nothing may turn that off.
if [ -d mobile/android ]; then
  if [ ! -s mobile/android/gradle/verification-metadata.xml ]; then
    fail "Gradle dependency verification: mobile/android/gradle/verification-metadata.xml is missing"
  elif git grep -nIE 'dependency[.-]verification([= ]+|[^A-Za-z]*)(off|lenient)' \
         -- mobile/android .github tools/*.sh ':!tools/verify.sh' 2>/dev/null | grep -q .; then
    fail "Gradle dependency verification is turned off or lenient somewhere"
  else
    pass "Gradle dependency verification is on (verification-metadata.xml)"
  fi
fi

# VERSION is the release, and every copy of it must agree (tools/version-check.sh, which the
# release workflow runs too). The notes of a release are its CHANGELOG section
# (tools/release-notes.sh, proved by its self-check).
if release=$(tools/version-check.sh 2>"$OUT"); then
  pass "every copy of the version matches VERSION ($release)"
else
  while IFS= read -r line; do fail "$line"; done < "$OUT"
fi
run "release notes are cut from the CHANGELOG correctly (tools/release-notes.sh --selfcheck)" tools/release-notes.sh --selfcheck
run "release notes are short and plain (tools/changelog-check.sh)" tools/changelog-check.sh
run "the release-notes check refuses what it should (tools/changelog-check.sh --selfcheck)" tools/changelog-check.sh --selfcheck

# ---------------------------------------------------------------- backend
# JaCoCo SKIPS, and the build passes, when the classes or the execution data are missing, so a
# floor that measured nothing reads as met. Data recorded against other class files (another
# compiler) counts those classes as uncovered, with only a warning. Both fail here.
# shellcheck disable=SC2329 # invoked through run
jacoco_gate() { # <goals...>
  local log rc
  log=$(mvn -B -f backend "$@" 2>&1); rc=$?
  printf '%s\n' "$log"
  if grep -qE 'Skipping JaCoCo (merge )?execution' <<< "$log"; then
    echo "JaCoCo skipped: no classes or no execution data, so nothing was measured" >&2; return 1
  fi
  if grep -qE 'do(es)? not match with execution data' <<< "$log"; then
    echo "JaCoCo's data was recorded against other class files; every job must use the same JDK" >&2
    return 1
  fi
  return "$rc"
}

# The integration tests alone (--part tests), or one shard of them. The unit tests run in the
# stage's checks instead; each shard's coverage data gets its own name for the merge.
backend_its() {
  local args=(-q -f backend verify -DskipUnitTests=true -Djacoco.destFile=target/jacoco-it.exec)
  local label="integration tests" picked
  if [ -n "$SHARD" ]; then
    if ! picked=$(node tools/ci/shards.mjs pick backend-it "${SHARD%/*}" "${SHARD#*/}" 2>&1); then
      fail "integration tests, shard $SHARD: $picked"; return
    fi
    args+=("-Dit.test=$(paste -sd, <<< "$picked")")
    label="integration tests, shard $SHARD ($(wc -l <<< "$picked") classes)"
  fi
  run "$label" mvn "${args[@]}"
}

# `changed`: every unit and architecture test (they take seconds), the ITs the diff touches, and
# AuthorizationIT's three route checks, which find an endpoint nobody listed wherever it was added.
AUTH_ROUTE_CHECKS="com.budgetowl.api.AuthorizationIT#listsEveryControllerEndpoint+everyListedEndpointReachesAController+answers401ToAnUnauthenticatedCallerOnEveryRouteTheApplicationMaps"
backend_changed() {
  local its=(${CHANGED_ITS[@]+"${CHANGED_ITS[@]}"})
  case " ${its[*]} " in
    *" com.budgetowl.api.AuthorizationIT "*) ;;  # the whole class runs, the route checks with it
    *) its+=("$AUTH_ROUTE_CHECKS") ;;
  esac
  run "compile + unit + architecture tests, ${#CHANGED_ITS[@]} integration test classes, the route checks" \
    mvn -q -f backend verify -Djacoco.skip=true "-Dit.test=$(IFS=,; echo "${its[*]}")"
}

if [ -n "$BACKEND" ]; then
  section "Backend (Java / Spring Boot)${PART:+, $PART}${SHARD:+ $SHARD}"
  if [ ! -f backend/pom.xml ]; then
    skip "backend build" "backend/ does not exist yet"
  elif [ "$MERGE" -eq 1 ]; then
    # CI's Backend job, given the unit job's output and every IT shard's in backend/target/shards/.
    run "every integration test class ran exactly once (tools/ci/shards.mjs check)" \
      node tools/ci/shards.mjs check backend-it --compiled backend/target/shards/unit/it-classes.txt \
        backend/target/shards/backend-it-*
    run "coverage threshold over the unit tests and every shard (JaCoCo)" \
      jacoco_gate jacoco:merge@merge-shards jacoco:report jacoco:check
  else
    [ "$PART" = tests ] || run "format (spotless:check)" mvn -q -f backend spotless:check

    if [ "$PART" = checks ]; then
      run "compile + unit + architecture tests" mvn -q -f backend test
      # For the Backend job: the ITs as javac built them, a list independent of the source walk
      # that assigns the shards (tools/ci/shards.mjs check --compiled).
      run "list the compiled integration test classes (tools/ci/shards.mjs compiled-its)" \
        node tools/ci/shards.mjs compiled-its backend/target/test-classes backend/target/it-classes.txt
    elif ! docker info >/dev/null 2>&1; then
      # Without Docker the integration tests cannot run at all, and a coverage number taken
      # without them is meaningless rather than merely lower.
      [ "$PART" = tests ] || run "compile + unit + architecture tests" mvn -q -f backend test
      missing "integration tests + coverage" "Docker not available for Testcontainers (ADR-0009)"
    elif [ "$PART" = tests ]; then
      backend_its
    elif [ "$BACKEND" = changed ]; then
      backend_changed
    else
      # One pass: compile, unit + architecture tests, then integration tests against a real
      # PostgreSQL via Testcontainers (ADR-0009). ArchUnit runs inside the unit phase.
      run "compile + unit + architecture + integration tests" mvn -q -f backend verify
      run "coverage threshold (JaCoCo)" jacoco_gate jacoco:check
    fi

    if [ "$PART" != tests ] && [ "$BACKEND" = full ]; then
      run "static analysis (SpotBugs)" mvn -q -f backend com.github.spotbugs:spotbugs-maven-plugin:4.10.4.1:check
      run "static analysis (PMD)"      mvn -q -f backend org.apache.maven.plugins:maven-pmd-plugin:check

      # The NVD feed needs an API key to be usable; without one the scan is rate-limited into
      # uselessness and would report "no vulnerabilities" because it never finished. Silence is
      # not a pass, so say which happened.
      if [ -n "${NVD_API_KEY:-}" ]; then
        run "dependency vulnerabilities (OWASP)" mvn -q -f backend dependency-check:check
      elif [ "$PART" = checks ]; then
        # CI's checks job holds no secret; its Dependency vulnerabilities job runs the scan.
        skip "dependency vulnerabilities (OWASP)" "CI's Dependency vulnerabilities job runs it, with the key"
      else
        # Deliberately not a hard local failure. The key is a repository SECRET (CI reads
        # secrets.NVD_API_KEY), so it is absent by design on a cloud session and on any machine
        # whose owner has not set one — making every such run red would train people to ignore a
        # red gate, which costs more than it buys. CI fails without it; here it is loud.
        missing "dependency vulnerabilities (OWASP)" \
          "NVD_API_KEY is not set — export it to run this locally (free key: https://nvd.nist.gov/developers/request-an-api-key). CI reads it from the repository secret"
      fi
    fi
  fi
fi

# --------------------------------------------------------------- frontend
# The Angular CLI reports usage to Google once someone says yes to its prompt. A gate run must not
# phone home on anyone's behalf (ADR-0016); angular.json says no as well, for a bare `ng serve`.
if [ -n "$FRONTEND" ] || [ "$HARNESS" -eq 1 ]; then export NG_CLI_ANALYTICS=false; fi

if [ -n "$FRONTEND" ]; then
  section "Frontend (Angular)"
  if [ ! -f frontend/package.json ]; then
    skip "frontend build" "frontend/ does not exist yet"
  else
    # The Angular CLI refuses to run at all on an unsupported Node and says so in its own words,
    # which surfaces here as three separate red checks that look like code failures. Check it once,
    # up front, and name the actual problem.
    required_node=$(node -p "require('./frontend/node_modules/@angular/cli/package.json').engines.node" 2>/dev/null || echo '')
    running_node=$(node -v 2>/dev/null || echo 'none')
    if [ -n "$required_node" ] && ! npx --prefix frontend semver -r "$required_node" "${running_node#v}" >/dev/null 2>&1; then
      missing "frontend toolchain" "Node $running_node does not satisfy Angular's requirement ($required_node)"
    else

    [ -d frontend/node_modules ] || run "install deps" npm --prefix frontend ci --no-audit --no-fund
    run "lint"                            npm --prefix frontend run lint
    # The backend has had spotless:check in this gate since slice 1; the frontend had no
    # equivalent, so 43 files had drifted from the house style and the format hook rewrote them
    # piecemeal inside whatever commit happened to touch them next.
    run "format (prettier)"               npm --prefix frontend run format:check
    run "typecheck"                       npm --prefix frontend run typecheck
    run "unit tests + coverage threshold" npm --prefix frontend run test:coverage
    run "build"                           npm --prefix frontend run build
    if [ "$FRONTEND" = full ] || [ "$AUDIT" -eq 1 ]; then
      run "npm audit (high+)"             npm --prefix frontend audit --audit-level=high
    fi
    fi
  fi
fi

# ------------------------------------------------------------- packaging
if [ -n "$PACKAGING" ]; then
  section "Packaging (Docker Compose)"
  if [ ! -f docker-compose.yml ]; then
    skip "compose validation" "docker-compose.yml does not exist yet"
  else
    # The compose file IS the product for a self-hoster (ADR-0016), so a typo in it is a shipped
    # bug. A dummy password only satisfies interpolation; nothing is started.
    run "compose file is valid" env DB_PASSWORD=verify-only docker compose config --quiet

    # First run must fail loudly with no password rather than defaulting to something weak.
    if DB_PASSWORD= docker compose config --quiet >/dev/null 2>&1; then
      fail "compose refuses to start without DB_PASSWORD"
    else
      pass "compose refuses to start without DB_PASSWORD"
    fi

    # The import size cap in nginx is tested, not just configured (file-import.md rule 3): a body
    # just under and just over it, through the real frontend/nginx.conf in the shipped image. The
    # same run proves its logs keep invitation and calendar tokens out (#157).
    if docker info >/dev/null 2>&1; then
      run "nginx holds the import cap and keeps tokens out of its logs" tools/nginx-check.sh
    else
      missing "nginx import cap and token-free logs" "Docker is not running"
    fi

    # A restore nobody has tested is a hope (docs/features/deployment.md). The real stack, from
    # nothing: set up a household, back up, delete the volume, restore, and check the data — plus
    # the refusals (data present without --replace, a changed file, a newer version's backup).
    # Its own Compose project and throwaway credentials; never your .env or your stack. About 90s
    # once the images exist; it builds them first if they do not.
    if docker info >/dev/null 2>&1; then
      run "backup, destroy the volume, restore (tools/deploy-check.sh)" tools/deploy-check.sh
    else
      missing "backup and restore round trip" "Docker is not running"
      # Its upgrade checks (disk space first, clean-up only after a healthy upgrade) use a
      # stand-in docker, so they run anyway.
      run "upgrade disk guard and clean-up, stand-in docker (tools/deploy-check.sh --upgrade-only)" \
        tools/deploy-check.sh --upgrade-only
    fi

    # Only the web port reaches the host, and only on loopback by default.
    published=$(env DB_PASSWORD=verify-only docker compose config 2>/dev/null | grep -c 'published:' || true)
    if [ "$published" -eq 1 ]; then
      pass "only one port is published to the host"
    else
      fail "only one port is published to the host (found $published)"
    fi
  fi
fi

# ---------------------------------------------------------------- mutation
# Deliberately NOT part of `all`: PIT and Stryker take minutes, and a slow gate is a gate people
# stop running. Coverage says a line was executed; mutation testing says a test would FAIL if
# that line were wrong (ADR-0024). CI runs it scoped to changed classes on PRs and fully on a
# schedule.
if [ "$TARGET" = "mutation" ]; then
  section "Mutation testing (slow)"
  if [ -f backend/pom.xml ]; then
    run "backend mutation score (PIT)" mvn -q -f backend org.pitest:pitest-maven:mutationCoverage
  else
    skip "backend mutation" "backend/ does not exist yet"
  fi
  # Stryker is an ADR-0024 follow-up that has not been done. Without this check the command
  # fails on a missing npm script, which reads as "mutation testing is broken" rather than
  # "it was never wired" — and a command that always fails is one nobody runs.
  if [ ! -f frontend/package.json ]; then
    skip "frontend mutation" "frontend/ does not exist yet"
  elif ! npm --prefix frontend run 2>/dev/null | grep -q '^  test:mutation$'; then
    skip "frontend mutation" "Stryker cannot drive ng test's in-memory vitest config — see the 2026-11-16 amendment to ADR-0024. Not a to-do."
  else
    run "frontend mutation score (Stryker)" npm --prefix frontend run test:mutation
  fi
  section "Result"
  if [ "$FAILED" -eq 0 ]; then printf '  \033[32mPASSED\033[0m\n'; exit 0
  else printf '  \033[31mFAILED\033[0m\n'; exit 1; fi
fi

# -------------------------------------------------------------------- ui
if [ -n "$FRONTEND" ] || [ "$HARNESS" -eq 1 ]; then
  section "UI validation harness"
  if [ ! -d tools/ui/node_modules ]; then
    skip "UI harness" "dependencies not installed (cd tools/ui && npm ci)"
  else
    # The harness has had a tsconfig since it was written and nothing that ran it, so a type
    # error sat in mock-api.ts across several slices — found by an agent reading the file, not by
    # the gate. The harness is what checks the app; it is worth checking too. Its own failure is
    # recorded but does not stop the checks below: a type error in one mock route should not
    # hide a real regression in the page.
    run "harness typecheck" bash -c "cd tools/ui && npx tsc -p tsconfig.json --noEmit"
  fi

  if [ ! -d tools/ui/node_modules ]; then
    : # already reported above
  elif [ "$FRONTEND" != full ]; then
    # `changed`: the harness proves itself if it changed. The live run is every page in both
    # viewports and themes, which is the slow part this mode exists to leave out.
    [ "$HARNESS" -eq 0 ] || run "harness self-check" tools/ui-check.sh --selfcheck
    printf '      not run here: the live UI checks (tools/ui-check.sh --serve). CI runs them, and a\n'
    printf '      frontend change needs them read before it is done (non-negotiable 8)\n'
  elif [ ! -f frontend/package.json ]; then
    # No app yet: at least prove the harness itself still works.
    run "harness self-check (no app yet)" tools/ui-check.sh --selfcheck
  elif [ -n "${UI_BASE_URL:-}" ] && curl -fsS --max-time 2 "$UI_BASE_URL" >/dev/null 2>&1; then
    # UI_BASE_URL names a build deliberately: use it, and say so, because whose build it is
    # matters. Without it, whatever happens to answer on :4200 is NOT trusted — with several
    # worktrees on one machine it was often another checkout's build (docs/memory/gotchas.md).
    printf '      against the app at UI_BASE_URL=%s\n' "$UI_BASE_URL"
    run "live UI checks" tools/ui-check.sh
    printf '      screenshots for review: tools/ui/artifacts/REVIEW.md\n'
  else
    # Nothing serving: START one rather than skipping.
    #
    # This used to skip, and that was the hole. Non-negotiable #7 says this script must pass
    # before the work is done; non-negotiable #8 says frontend changes are checked in a real
    # browser. With a skip here, #7 passed while #8's check never ran — and on a clean machine,
    # a fresh clone or CI, skipping was the DEFAULT. The one thing the project calls
    # non-negotiable was the one most likely to be absent, and the output said PASSED.
    #
    # It costs a dev-server start-up on a run that would otherwise have skipped. That is the
    # price of the check being real, and it is small beside shipping a page nobody looked at.
    printf '      starting an app from this checkout (adds a dev-server start to this run)\n'
    # One UI run at a time on a machine: the dev server's port and the harness's artifacts are
    # shared. flock where it exists (Linux, CI); without it the run is as before.
    if command -v flock >/dev/null 2>&1; then
      run "live UI checks (own server)" flock "${UI_LOCK:-/tmp/budgetowl-ui.lock}" tools/ui-check.sh --serve
    else
      run "live UI checks (own server)" tools/ui-check.sh --serve
    fi
    printf '      screenshots for review: tools/ui/artifacts/REVIEW.md\n'
  fi
fi

# ---------------------------------------------------------------- mobile
# `flutter test` with coverage, every file or one shard's (--part tests), and a record of which
# files ran, for the guard that puts the shards back together.
mobile_tests() {
  local files=() label="tests + coverage"
  if [ -n "$SHARD" ]; then
    mapfile -t files < <(node tools/ci/shards.mjs pick mobile "${SHARD%/*}" "${SHARD#*/}")
    [ ${#files[@]} -gt 0 ] || { fail "tests, shard $SHARD: nothing picked (tools/ci/shards.mjs)"; return; }
    label="tests + coverage, shard $SHARD (${#files[@]} files)"
  fi
  mkdir -p mobile/coverage && rm -f mobile/coverage/tests.json mobile/coverage/lcov.info
  # shellcheck disable=SC2016 # expanded by the inner shell
  run "$label" bash -c 'cd mobile && flutter test --no-pub --coverage --file-reporter json:coverage/tests.json "$@"' \
    _ ${files[@]+"${files[@]}"}
}

if [ -n "$MOBILE" ]; then
  section "Mobile (Flutter)${PART:+, $PART}${SHARD:+ $SHARD}"
  if [ ! -f mobile/pubspec.yaml ]; then
    skip "mobile build" "mobile/ does not exist yet"
  elif [ "$MERGE" -eq 1 ]; then
    # CI's Mobile job, given every test shard's output in mobile/coverage/shards/. Needs no Flutter.
    rm -f mobile/coverage/lcov.info
    run "every test file ran exactly once (tools/ci/shards.mjs check)" \
      node tools/ci/shards.mjs check mobile mobile/coverage/shards/mobile-tests-*
    run "coverage merged from every shard" \
      node tools/ci/shards.mjs merge-lcov mobile/coverage/lcov.info mobile/coverage/shards/mobile-tests-*/lcov.info
    run "lib/core line coverage >= 80%" tools/mobile-coverage.sh 80
  elif ! command -v flutter >/dev/null 2>&1; then
    missing "mobile build" "flutter not on PATH"
  else
    # docs/features/mobile-app.md, Testing. Every step runs inside mobile/.
    # The flutter and dart tools report usage to Google unless told not to. A gate run (here or
    # in CI) must not phone home on anyone's behalf (ADR-0016), so every step suppresses it.
    export FLUTTER_SUPPRESS_ANALYTICS=true DART_SUPPRESS_ANALYTICS=true
    mob() { bash -c "cd mobile && $1"; }
    run "dependencies, from the lockfile only" mob "flutter pub get --enforce-lockfile"
    if [ "$PART" != tests ]; then
      # Generated sources are left as their generators write them; everything else is formatted.
      run "format (dart format)" mob "find lib test tool -name '*.dart' -not -path 'lib/l10n/*' \
        -not -path 'lib/core/theme/tokens.dart' -print0 \
        | xargs -0 dart format --output=none --set-exit-if-changed"
      run "design tokens are current (tools/mobile-tokens.sh)" tools/mobile-tokens.sh --check
      run "strings are current (tools/mobile-l10n.sh)"        tools/mobile-l10n.sh --check
      run "analyze"                 mob "flutter analyze --no-pub"
      # The guards: no double for money, the token only in TokenStore, no redirects, no cleartext,
      # no trust-anyway, nothing printed, no address shipped, tokens-only styling, the platform
      # configs. They also run in the suite below; named here so a failure says which rule broke.
      run "architecture and platform guards" mob "flutter test --no-pub test/architecture"
    fi
    if [ "$PART" = tests ]; then
      mobile_tests
    elif [ "$MOBILE" = changed ]; then
      if [ ${#CHANGED_DART[@]} -gt 0 ]; then
        # shellcheck disable=SC2016 # expanded by the inner shell
        run "the tests the diff touches (${#CHANGED_DART[@]} files)" \
          bash -c 'cd mobile && flutter test --no-pub "$@"' _ "${CHANGED_DART[@]}"
      else
        printf '      no test file is affected beyond the guards\n'
      fi
    elif [ -z "$PART" ]; then
      run "tests + coverage"        mob "flutter test --no-pub --coverage"
      run "lib/core line coverage >= 80%" tools/mobile-coverage.sh 80
    fi
    # The real Android build: manifest, network security config and backup rules must compile into
    # an APK, and the native SQLCipher build hook must succeed. Needs the Android SDK.
    if [ "$PART" = tests ] || [ "$MOBILE" != full ]; then
      :
    elif [ -n "${ANDROID_HOME:-}" ] && [ -d "${ANDROID_HOME}" ]; then
      run "Android debug build (flutter build apk --debug)" mob "flutter build apk --debug --no-pub"
    else
      missing "Android debug build" "ANDROID_HOME is not set to an Android SDK"
    fi
  fi
fi

# ------------------------------------------------------------ user guide
section "User guide"
if [ -d userguide ]; then
  run "user guide integrity" tools/userguide-check.sh
else
  skip "user guide" "userguide/ does not exist"
fi

# ------------------------------------------------------------------ docs
section "Documentation"
missing=0
for f in CLAUDE.md docs/README.md docs/architecture/security-model.md docs/adr/README.md docs/features/README.md; do
  [ -f "$f" ] || { fail "missing $f"; missing=1; }
done
[ "$missing" -eq 0 ] && pass "required docs present"

# broken relative links inside docs/
broken=0
while IFS= read -r src; do
  while IFS= read -r link; do
    case "$link" in http*|\#*|mailto:*) continue ;; esac
    target="$(dirname "$src")/${link%%#*}"
    [ -e "$target" ] || { fail "broken link in $src -> $link"; broken=1; }
  done < <(grep -oE '\]\([^)]+\)' "$src" 2>/dev/null | sed 's/^](//;s/)$//')
done < <(find docs -name '*.md')
[ "$broken" -eq 0 ] && pass "no broken relative links in docs/"

# ---------------------------------------------------------------- summary
section "Result"
if [ ${#SKIPPED[@]} -gt 0 ]; then
  printf '  \033[33mskipped:\033[0m %s\n' "$(IFS=,; echo "${SKIPPED[*]}")"
  printf '  A skip is not a pass. Say so when you report this.\n'
fi
# A green run here is not a green CI run, and saying so once is cheaper than the round trip.
# Slice 2 passed this script and then failed CI on two gates it does not contain.
if [ "$TARGET" = "all" ]; then
  printf '  \033[33mnot run here:\033[0m mutation testing (tools/verify.sh mutation), CodeQL, Trivy image scan\n'
  printf '  CI runs those. PASSED below means this script, not the pull request.\n'
elif [ "$TARGET" = "changed" ]; then
  printf '  \033[33mthis was "changed", a fast inner loop:\033[0m only the tests the diff touches ran. Not run:\n'
  printf '  the other integration and Flutter tests, coverage floors, SpotBugs, PMD, OWASP, the APK and\n'
  printf '  the live UI checks. CI runs all of it, and tools/verify.sh with no arguments is the gate.\n'
elif [ -n "$PART$SHARD" ] || [ "$MERGE" -eq 1 ]; then
  printf '  \033[33mthis was part of the %s stage\033[0m; the %s job in CI checks that the parts add up.\n' \
    "$TARGET" "$( [ "$TARGET" = backend ] && echo Backend || echo Mobile )"
fi
if [ "$FAILED" -eq 0 ]; then
  printf '  \033[32mPASSED\033[0m\n'; exit 0
else
  printf '  \033[31mFAILED\033[0m — fix it, or say plainly what is broken.\n'; exit 1
fi
