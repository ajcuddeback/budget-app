#!/usr/bin/env bash
# What `tools/verify.sh changed` runs, and why: the tests a diff touches, worked out from paths.
#
#   tools/changed.sh [--base REF]    the diff from the merge-base with origin/main (or REF), plus
#                                    uncommitted and untracked files
#   tools/changed.sh --paths FILE    for the paths listed in FILE, one per line ("-" for stdin)
#   tools/changed.sh --selfcheck     prove the mapping on synthetic diffs
#
# This is a FAST INNER LOOP and nothing more. It guesses from names and packages, and a guess can
# miss a test that a change breaks. CI runs every test on every pull request, and `tools/verify.sh`
# with no arguments is still what "done" means (CLAUDE.md, non-negotiable 7).
#
# Output, one line each, tab-separated: <what> <value> <why>
#   backend  full|its     the whole backend stage, or the unit tests plus the ITs listed as `it`
#   it       <class>      an integration test class to run
#   mobile   full|tests   the whole mobile stage, or its checks plus the files listed as `dart`
#   dart     <file>       a Flutter test file to run (relative to mobile/)
#   frontend changed      lint, format, typecheck, unit tests and build
#   audit    npm          npm audit too: the frontend's dependencies changed
#   harness  ui           the UI harness changed: its typecheck and self-check
#   packaging full        the Compose stage
#   checked  <path>       nothing extra: docs, workflows, tools and release files, which only
#                         the checks every verify.sh run does (hygiene, docs, user guide) cover
# When in doubt it says `full`: a migration, the pom, configuration, security or shared test
# support could break any test, and a name cannot say which.
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

say() { printf '%s\t%s\t%s\n' "$1" "$2" "$3"; }

# The simple names of every IT class, with their files: "<file> <Name>".
it_index() {
  find backend/src/test/java -name '*IT.java' 2>/dev/null | sort | while IFS= read -r f; do
    printf '%s %s\n' "$f" "$(basename "$f" .java)"
  done
}

fqcn() { local f="${1#backend/src/test/java/}"; f="${f%.java}"; printf '%s' "${f//\//.}"; }

# The ITs a changed backend main class plausibly reaches: those named after it, those whose source
# names it, and those named after its feature (com.budgetowl.<feature>: DebtIT, DebtTypeUpgradeIT).
backend_its_for() { # <main java path>
  local path="$1" name feature rel
  name=$(basename "$path" .java)
  rel="${path#backend/src/main/java/com/budgetowl/}"
  feature="${rel%%/*}"
  while read -r file it; do
    local lower="${it,,}"
    if [[ "$it" == "$name"* ]]; then
      say it "$(fqcn "$file")" "named after $name"
    elif [ "$feature" != "$rel" ] && { [[ "$lower" == "$feature"* ]] || [[ "$lower" == "${feature%s}"* ]]; }; then
      say it "$(fqcn "$file")" "named after the $feature feature"
    elif grep -qw -- "$name" "$file" 2>/dev/null; then
      say it "$(fqcn "$file")" "its source names $name"
    fi
  done < <(it_index)
}

# Flutter test files that import anything from a folder of lib/ (features/debt/ and so on).
dart_tests_importing() { # <folder under lib/, e.g. features/debt/>
  grep -rlF --include='*_test.dart' -- "package:budget_owl/$1" mobile/test 2>/dev/null | sort \
    | sed 's|^mobile/||'
}

# A changed feature's own tests; the tests of every feature whose code imports it (Home shows the
# debts, so a debt change runs Home's tests); and the tests that drive the whole app (app.dart).
mobile_feature_tests() { # <path under mobile/lib/features/>
  local own="${1#mobile/lib/features/}" other t
  own="features/${own%%/*}/"
  while IFS= read -r t; do say dart "$t" "imports $own"; done < <(dart_tests_importing "$own")
  while IFS= read -r other; do
    while IFS= read -r t; do say dart "$t" "imports $other, whose code imports $own"; done \
      < <(dart_tests_importing "$other")
  done < <(grep -rlF --include='*.dart' -- "package:budget_owl/$own" mobile/lib/features 2>/dev/null \
             | sed -E 's|^mobile/lib/(features/[^/]+/).*|\1|' | sort -u | grep -vxF -- "$own")
  while IFS= read -r t; do say dart "$t" "drives the whole app (app.dart)"; done \
    < <(dart_tests_importing app.dart)
}

classify() { # <path>
  local p="$1" name
  case "$p" in
    # ------------------------------------------------------------------ backend
    backend/Dockerfile|backend/Dockerfile.dockerignore)
      say packaging full "$p builds the API image" ;;
    backend/src/main/java/com/budgetowl/config/*|backend/src/main/java/com/budgetowl/common/*|\
    backend/src/main/java/com/budgetowl/BudgetOwlApplication.java)
      say backend full "$p is configuration or shared code every endpoint uses" ;;
    # Who may do what: membership and roles (household/service), the instance administrator, and
    # anything named security or auth, main or test. Every endpoint's authorization leans on these.
    backend/src/main/java/com/budgetowl/household/service/*|\
    backend/src/main/java/com/budgetowl/admin/service/AdministratorAccess.java|\
    backend/*/security/*|backend/*/auth*/*)
      say backend full "$p decides who may do what, which every endpoint relies on" ;;
    backend/src/main/java/*.java)
      say backend its "$p changed"
      backend_its_for "$p" ;;
    backend/src/test/java/*IT.java)
      say backend its "$p changed"
      [ -f "$p" ] && say it "$(fqcn "$p")" "this test changed" ;;
    backend/src/test/java/*Test.java)
      say backend its "$p changed (every unit test runs anyway)" ;;
    backend/src/test/java/*)
      say backend full "$p is shared test support" ;;
    backend/*)
      # pom.xml, application.yml, migrations, static-analysis rules: no name says which test cares.
      say backend full "$p affects the whole backend (build, configuration or schema)" ;;

    # ----------------------------------------------------------------- frontend
    frontend/Dockerfile|frontend/nginx.conf)
      say packaging full "$p builds or configures the web image" ;;
    frontend/package.json|frontend/package-lock.json)
      say frontend changed "$p changed"
      say audit npm "$p: the dependencies changed" ;;
    frontend/*)
      say frontend changed "$p changed" ;;
    tools/ui/*)
      say harness ui "$p is the UI harness" ;;

    # ------------------------------------------------------------------- mobile
    mobile/lib/features/*)
      say mobile tests "$p changed"
      mobile_feature_tests "$p" ;;
    mobile/test/*_test.dart)
      say mobile tests "$p changed"
      [ -f "$p" ] && say dart "${p#mobile/}" "this test changed" ;;
    mobile/test/goldens/*)
      say mobile tests "$p is a golden or its harness"
      while IFS= read -r t; do say dart "${t#mobile/}" "a golden test"; done \
        < <(find mobile/test/goldens -name '*_test.dart' | sort) ;;
    mobile/test/fixtures/*)
      name=$(basename "$p")
      if grep -rqF --include='*.dart' --exclude='*_test.dart' -- "$name" mobile/test \
         || ! grep -rqF --include='*_test.dart' -- "$name" mobile/test; then
        say mobile full "$p is a fixture read through shared support, or named by no test"
      else
        say mobile tests "$p is a recorded fixture"
        while IFS= read -r t; do say dart "${t#mobile/}" "reads $name"; done \
          < <(grep -rlF --include='*_test.dart' -- "$name" mobile/test | sort)
      fi ;;
    mobile/*)
      # lib/core, lib/shared, l10n, the app shell, test support, pubspec, the platform folders.
      say mobile full "$p is shared by every screen, or is the build" ;;

    # ------------------------------------------------------------ everything else
    design/*)
      say frontend changed "$p is the design system"
      say mobile tests "$p is the design system (the token check runs)" ;;
    docker-compose.yml|deploy/*)
      say packaging full "$p is the Compose stack" ;;
    tools/mobile-*.sh)
      say mobile tests "$p is a mobile check" ;;
    *)
      say checked "$p" "no test maps to it; the checks every verify.sh run does still apply" ;;
  esac
}

changed_paths() { # <ref>
  local base
  if ! base=$(git merge-base HEAD "$1" 2>/dev/null); then
    echo "no merge-base with $1: run git fetch origin main, or name a branch with --base" >&2
    return 1
  fi
  { git diff --name-only --no-renames "$base"; git ls-files --others --exclude-standard; } | sort -u
}

select_for() { # reads paths on stdin; prints the selection, de-duplicated, in a stable order
  local p
  while IFS= read -r p; do [ -n "$p" ] && classify "$p"; done | awk -F'\t' '!seen[$1 FS $2]++'
}

selfcheck() {
  local failed=0 out
  expect() { # <name> <paths, newline-separated> <grep -E pattern that must match> [pattern that must NOT]
    out=$(printf '%s\n' "$2" | select_for)
    if ! grep -qE -- "$3" <<< "$out"; then
      printf '  FAILED: %s (wanted /%s/, got:\n%s)\n' "$1" "$3" "$out"; failed=1
    elif [ -n "${4:-}" ] && grep -qE -- "$4" <<< "$out"; then
      printf '  FAILED: %s (did not want /%s/, got:\n%s)\n' "$1" "$4" "$out"; failed=1
    else
      printf '  ok: %s\n' "$1"
    fi
  }
  expect "a migration runs the whole backend" "backend/src/main/resources/db/migration/V99__x.sql" '^backend	full'
  expect "the pom runs the whole backend" "backend/pom.xml" '^backend	full'
  expect "security config runs the whole backend" "backend/src/main/java/com/budgetowl/config/SecurityConfig.java" '^backend	full'
  expect "a household service runs the whole backend" "backend/src/main/java/com/budgetowl/household/service/HouseholdService.java" '^backend	full'
  expect "the administrator check runs the whole backend" "backend/src/main/java/com/budgetowl/admin/service/AdministratorAccess.java" '^backend	full'
  expect "a security folder runs the whole backend" "backend/src/main/java/com/budgetowl/bank/security/Anything.java" '^backend	full'
  expect "an auth folder runs the whole backend" "backend/src/main/java/com/budgetowl/auth/service/Login.java" '^backend	full'
  expect "an auth test folder runs the whole backend" "backend/src/test/java/com/budgetowl/auth/persistence/UserAccountRepositoryIT.java" '^backend	full'
  expect "another admin service is mapped, not whole" "backend/src/main/java/com/budgetowl/admin/service/BackupRecordReader.java" '^backend	its' '^backend	full'
  expect "shared test support runs the whole backend" "backend/src/test/java/com/budgetowl/api/ApiTestBase.java" '^backend	full'
  expect "a debt service runs the debt ITs" "backend/src/main/java/com/budgetowl/debt/service/DebtService.java" \
    '^it	com\.budgetowl\.api\.DebtIT	' '^backend	full'
  expect "a debt service does not run the goal ITs" "backend/src/main/java/com/budgetowl/debt/service/DebtService.java" \
    '^backend	its' '^it	com\.budgetowl\.api\.GoalIT	'
  expect "a changed IT runs itself" "backend/src/test/java/com/budgetowl/api/GoalIT.java" '^it	com\.budgetowl\.api\.GoalIT	this test changed'
  expect "a unit test runs no IT" "backend/src/test/java/com/budgetowl/domain/MoneyTest.java" '^backend	its' '^it	'
  expect "a mobile feature runs its tests" "mobile/lib/features/debt/debt_screen.dart" \
    '^dart	test/features/debt/[a-z_]+_test\.dart	' '^mobile	full'
  expect "a mobile feature does not run an unrelated one's" "mobile/lib/features/debt/debt_screen.dart" '^mobile	tests' '^dart	test/features/categories/'
  expect "a mobile feature runs the tests of features that use it" "mobile/lib/features/debt/debt_screen.dart" \
    '^dart	test/features/goals/[a-z_]+_test\.dart	imports features/goals/, whose code imports features/debt/'
  expect "test support is never run as a test" "mobile/lib/features/whats_new/whats_new_screen.dart" \
    '^dart	test/features/whats_new/' '^dart	test/support/'
  expect "lib/core runs the whole mobile suite" "mobile/lib/core/money/money.dart" '^mobile	full'
  expect "the lockfile runs the whole mobile suite" "mobile/pubspec.lock" '^mobile	full'
  expect "a frontend file runs the frontend checks" "frontend/src/app/app.ts" '^frontend	changed' '^audit'
  expect "the frontend lockfile adds npm audit" "frontend/package-lock.json" '^audit	npm'
  expect "the compose file runs packaging" "docker-compose.yml" '^packaging	full'
  expect "a doc needs nothing extra" "docs/guides/testing-style.md" '^checked	' '^(backend|mobile|frontend)	'
  expect "a mixed diff selects each stack" "$(printf '%s\n' backend/src/test/java/com/budgetowl/api/GoalIT.java mobile/test/core/money_test.dart frontend/src/main.ts)" \
    '^dart	test/core/money_test\.dart'
  return "$failed"
}

case "${1:-}" in
  --selfcheck) selfcheck ;;
  --paths)
    if [ "${2:-}" = "-" ]; then select_for
    elif [ -f "${2:-}" ]; then select_for < "$2"
    else echo "usage: tools/changed.sh --paths FILE|-" >&2; exit 2
    fi ;;
  ""|--base)
    if [ "${1:-}" = --base ] && [ -z "${2:-}" ]; then echo "usage: tools/changed.sh --base REF" >&2; exit 2; fi
    paths=$(changed_paths "${2:-origin/main}") || exit 1
    printf '%s\n' "$paths" | select_for ;;
  *) sed -n '2,30p' "$0" | sed 's/^# \{0,1\}//'; exit 2 ;;
esac
