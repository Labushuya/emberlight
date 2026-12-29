#!/usr/bin/env bash
# Prüfliste für PRs beim Rückbau und Umbau (docs/FUNKTIONSKATALOG.md, "Prüfung bei Rückbau und Umbau").
# Vergleicht zwei Stände und gibt aus, was entfernt oder abgeschwächt wurde. Liest nur aus Git.
#
# Aufruf:  scripts/pruefung-umbau.sh [BASIS] [STAND]
#          BASIS: Vorgabe origin/main. STAND: Vorgabe HEAD. Verglichen wird ab dem gemeinsamen Vorfahren.
set -euo pipefail
export LC_ALL=C

cd "$(git rev-parse --show-toplevel)"
base_ref=${1:-origin/main}
head_ref=${2:-HEAD}
base=$(git merge-base "$base_ref" "$head_ref")
head=$(git rev-parse --verify "$head_ref^{commit}")

files() { git ls-tree -r --name-only "$1" | { grep -E "$2" || true; }; }

# "Klasse#Testname" aller Tests eines Stands, mit der Zahl der Prüfungen im Test: "Klasse#Name<TAB>Zahl".
tests_of() {
  { git grep -nE '' "$1" -- '*/src/test/*.kt' '*/src/androidTest/*.kt' || true; } | awk '
    {
      line = $0
      sub(/^[^:]*:/, "", line)                       # Stand
      path = line; sub(/:.*/, "", path)
      text = line; sub(/^[^:]*:[0-9]+:/, "", text)
      if (path != file) { flush(); file = path; cls = path; sub(/.*\//, "", cls); sub(/\.kt$/, "", cls); pending = 0 }
      if (text ~ /^[ \t]*@Test([^A-Za-z]|$)/) { flush(); pending = 1 }
      else if (text ~ /^[ \t]*@(Before|After|Rule|get:Rule)/) { flush() }
      else if (text ~ /^[ \t]*(private|companion)([ \t]|$)/ && !pending) { flush() }
      if (pending && text ~ /(^|[ \t])fun[ \t]/) {
        t = text; sub(/.*fun[ \t]+/, "", t)
        if (t ~ /^`/) { sub(/^`/, "", t); sub(/`.*/, "", t) } else { sub(/\(.*/, "", t) }
        name = cls "#" t; count = 0; pending = 0
      }
      if (name != "" && text ~ /(assert[A-Za-z]*[ \t]*[({]|await[A-Za-z]*\(|verify[A-Za-z]*\(|captureRoboImage|captureGolden|fail\()/) count++
    }
    function flush() { if (name != "") print name "\t" count; name = "" }
    END { flush() }
  ' | sort
}

# Namen aller Texte: "Datei Typ Name".
strings_of() {
  for f in $(files "$1" 'src/[a-z]+/res/values[^/]*/[^/]*\.xml$'); do
    git show "$1:$f" |
      { grep -oE '<(string|plurals|string-array) +name="[^"]+"' || true; } |
      sed -E "s#<([a-z-]+) +name=\"([^\"]+)\"#$f \1 \2#"
  done | sort
}

section() { printf '\n== %s\n' "$1"; }
list() { if [ -n "$1" ]; then printf '%s\n' "$1" | sed 's/^/  /'; else echo "  (nichts)"; fi; }

tmp=$(git rev-parse --git-path pruefung-umbau)
mkdir -p "$tmp"
tests_of "$base" >"$tmp/tests.base"
tests_of "$head" >"$tmp/tests.head"
cut -f1 "$tmp/tests.base" | sort -u >"$tmp/names.base"
cut -f1 "$tmp/tests.head" | sort -u >"$tmp/names.head"

echo "Vergleich $base_ref ($(git rev-parse --short "$base")) -> $head_ref ($(git rev-parse --short "$head"))"
echo "Tests: $(wc -l <"$tmp/names.base" | tr -d ' ') -> $(wc -l <"$tmp/names.head" | tr -d ' ')"

section "Entfernte Testdateien"
list "$(git diff --no-renames --diff-filter=D --name-only "$base" "$head" -- '*/src/test/*.kt' '*/src/androidTest/*.kt' '*/src/test/*.mjs' '*/src/test/*.js')"

section "Entfernte oder umbenannte Tests"
list "$(comm -23 "$tmp/names.base" "$tmp/names.head")"

section "Weniger Prüfungen in einem Test (Hinweis, von Hand ansehen)"
list "$(join -t "$(printf '\t')" "$tmp/tests.base" "$tmp/tests.head" | awk -F '\t' '$3 < $2 { print $1 ": " $2 " -> " $3 }')"

section "Neu übersprungene Tests (@Ignore, Assume, exclude)"
list "$(git diff -U0 "$base" "$head" -- '*.kt' '*.kts' |
  awk '/^\+\+\+ /{f=substr($0,7)} /^\+[^+]/ && (/@Ignore|assume(True|False|That)|Assume\./ || (f ~ /\.kts$/ && /exclude(TestsMatching)?[ (]/)) {print f ": " substr($0,2)}')"

section "Goldens: entfernt"
list "$(git diff --no-renames --diff-filter=D --name-only "$base" "$head" -- '*/src/test/screenshots/*')"
section "Goldens: geändert"
list "$(git diff --no-renames --diff-filter=M --name-only "$base" "$head" -- '*/src/test/screenshots/*')"
section "Goldens: neu"
list "$(git diff --no-renames --diff-filter=A --name-only "$base" "$head" -- '*/src/test/screenshots/*')"

section "Entfernte Texte"
strings_of "$base" >"$tmp/strings.base"
strings_of "$head" >"$tmp/strings.head"
list "$(comm -23 "$tmp/strings.base" "$tmp/strings.head")"

section "Entfernte Dateien der Gäste-Seite und Assets"
list "$(git diff --no-renames --diff-filter=D --name-only "$base" "$head" -- '*/src/main/assets/*')"

section "Manifest und festgehaltene Listen"
list "$(git diff -U0 "$base" "$head" -- '*AndroidManifest.xml' '*/src/test/resources/regression/manifest-*.txt' '*/res/xml/*.xml' |
  awk '/^\+\+\+ |^--- /{ if ($2 != "/dev/null") { f=$2; sub(/^[ab]\//,"",f) }; next } /^[+-]/ && !/^[+-][ \t]*(<!--|$)/ { print f ": " $0 }')"

section "Room-Schema (Datenbank, Entitäten, Migrationen)"
schema_files=$( { git grep -lE '@(Database|Entity)\b|Migration\(' "$base" -- '*/src/main/*.kt' || true
  git grep -lE '@(Database|Entity)\b|Migration\(' "$head" -- '*/src/main/*.kt' || true; } | sed 's/^[^:]*://' | sort -u)
if [ -n "$schema_files" ]; then
  # shellcheck disable=SC2086
  list "$(git diff -U0 "$base" "$head" -- $schema_files |
    awk '/^\+\+\+ |^--- /{ if ($2 != "/dev/null") { f=$2; sub(/^[ab]\//,"",f); sub(/.*\//,"",f) }; next }
      /^[+-]/ && /@Entity|@Database|@ColumnInfo|@PrimaryKey|version *=|Migration\(|ALTER |CREATE |DROP |::class,|tableName|indices|Index\(/ { print f ": " $0 }')"
else
  list ""
fi

section "Abhängigkeiten und Module"
list "$(git diff -U0 "$base" "$head" -- '*.gradle.kts' 'gradle/libs.versions.toml' 'build-logic/*' |
  awk '/^\+\+\+ |^--- /{ if ($2 != "/dev/null") { f=$2; sub(/^[ab]\//,"",f) }; next }
    /^[+-]/ && !/^[+-][ \t]*(\/\/|\/\*|\*|#|$)/ && (/[Ii]mplementation|api\(|ksp|include\(|project\(|id\(|^[+-][A-Za-z0-9_.-]+ *=|minBound/) { print f ": " $0 }')"
echo
