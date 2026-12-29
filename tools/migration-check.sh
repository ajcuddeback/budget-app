#!/usr/bin/env bash
# A merged migration never changes or disappears (CLAUDE.md non-negotiables 4 and 11).
#
#   tools/migration-check.sh              check the migrations against the record
#   tools/migration-check.sh --add        append a line for each migration not yet recorded
#   tools/migration-check.sh --selfcheck  prove each rule refuses the mistake it exists for
#
# The record is backend/src/main/resources/db/migration-versions.txt, one line per migration:
#
#   <version> <sha256 of the file> <file name>
#
# It only grows. The check fails when:
#   1. a recorded migration's file is gone, or its bytes no longer match the recorded checksum;
#   2. a migration file has no line (run --add, and commit the record with the migration);
#   3. a line recorded on origin/main has been changed or removed from the record (skipped, with
#      a note, where origin/main is not fetched, such as CI's shallow checkout of a pull request).
# A migration not yet merged may still change: edit its own line by hand in the same change.
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

check() { # check <migration dir> <record> [<record on main, or "">]
  local dir="$1" record="$2" main="${3:-}" problems=0 version sum name file
  say() { printf '%s\n' "$1"; problems=1; }
  [ -f "$record" ] || { say "no record at $record"; return 1; }

  declare -A recorded=()
  while read -r version sum name; do
    [ -n "$version" ] || continue
    recorded[$name]=1
    file="$dir/$name"
    if [ ! -f "$file" ]; then
      say "$name ($version) is recorded but its file is gone: a merged migration is never deleted"
    elif [ "$(sha256sum "$file" | cut -d' ' -f1)" != "$sum" ]; then
      say "$name ($version) no longer matches its recorded checksum: a merged migration is never edited; write a new one"
    fi
  done < "$record"

  for file in "$dir"/V*__*.sql; do
    [ -e "$file" ] || continue
    name=$(basename "$file")
    [ -n "${recorded[$name]:-}" ] || say "$name is not recorded: run tools/migration-check.sh --add and commit the record"
  done

  if [ -n "$main" ]; then
    while IFS= read -r line; do
      [ -n "$line" ] || continue
      grep -qxF -- "$line" "$record" || say "a line recorded on main was changed or removed: $line"
    done < "$main"
  fi
  return "$problems"
}

DIR=backend/src/main/resources/db/migration
RECORD=backend/src/main/resources/db/migration-versions.txt

add() {
  local file name version
  touch "$RECORD"
  while IFS= read -r file; do
    name=$(basename "$file")
    grep -qE " ${name//./[.]}\$" "$RECORD" && continue
    version=${name%%__*}
    printf '%s %s %s\n' "$version" "$(sha256sum "$file" | cut -d' ' -f1)" "$name" >> "$RECORD"
    echo "recorded $name"
  done < <(find "$DIR" -name 'V*__*.sql' | sort -V)
}

selfcheck() {
  local failed=0 out
  tmp=$(mktemp -d "${TMPDIR:-/tmp}/migration-check.XXXXXX")
  trap 'rm -rf "$tmp"' EXIT
  fresh() {
    rm -rf "$tmp/m" && mkdir "$tmp/m"
    printf 'CREATE TABLE a (id int);\n' > "$tmp/m/V1__a.sql"
    printf 'CREATE TABLE b (id int);\n' > "$tmp/m/V2__b.sql"
    (cd "$tmp/m" && for f in V1__a.sql V2__b.sql; do
      printf '%s %s %s\n' "${f%%__*}" "$(sha256sum "$f" | cut -d' ' -f1)" "$f"; done) > "$tmp/record"
    cp "$tmp/record" "$tmp/main"
  }
  fresh
  out=$(check "$tmp/m" "$tmp/record" "$tmp/main") || { printf 'a clean record fails: %s\n' "$out"; return 1; }
  # name|what the refusal must say|sabotage
  local -a cases=(
    "a merged migration edited|no longer matches|printf 'DROP TABLE a;\n' >> \"\$tmp/m/V1__a.sql\""
    "a merged migration deleted|its file is gone|rm \"\$tmp/m/V2__b.sql\""
    "a new migration not recorded|is not recorded|printf 'x\n' > \"\$tmp/m/V3__c.sql\""
    "an edit hidden by rewriting the record|recorded on main was changed|printf 'DROP TABLE a;\n' >> \"\$tmp/m/V1__a.sql\"; sed -i \"1s/ [0-9a-f]* / \$(sha256sum \"\$tmp/m/V1__a.sql\" | cut -d' ' -f1) /\" \"\$tmp/record\""
    "a deletion hidden by dropping its line|recorded on main was changed|rm \"\$tmp/m/V2__b.sql\"; sed -i '2d' \"\$tmp/record\""
  )
  local entry name expect sabotage
  for entry in "${cases[@]}"; do
    name="${entry%%|*}"; entry="${entry#*|}"; expect="${entry%%|*}"; sabotage="${entry#*|}"
    fresh
    eval "$sabotage"
    if out=$(check "$tmp/m" "$tmp/record" "$tmp/main"); then
      printf '  NOT refused: %s\n' "$name"; failed=1
    elif ! grep -qF -- "$expect" <<< "$out"; then
      printf '  refused for the wrong reason: %s (%s)\n' "$name" "$(tr '\n' ';' <<< "$out")"; failed=1
    else
      printf '  refused: %s\n' "$name"
    fi
  done
  return "$failed"
}

case "${1:-}" in
  --add) add ;;
  --selfcheck) selfcheck ;;
  "")
    main=""
    if git rev-parse -q --verify origin/main >/dev/null 2>&1 \
        && git cat-file -e "origin/main:$RECORD" 2>/dev/null; then
      main=$(mktemp "${TMPDIR:-/tmp}/migration-record.XXXXXX")
      trap 'rm -f "$main"' EXIT
      git show "origin/main:$RECORD" > "$main"
    else
      echo "  (origin/main's record is not here, so only the files are checked against the record)"
    fi
    check "$DIR" "$RECORD" "$main"
    ;;
  *) sed -n '2,17p' "$0" | sed 's/^# \{0,1\}//'; exit 2 ;;
esac
