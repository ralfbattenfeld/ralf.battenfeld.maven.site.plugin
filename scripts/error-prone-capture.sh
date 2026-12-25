#!/usr/bin/env bash
#
# Captures Error Prone (javac) diagnostics from a Maven build and writes them as
# per-module `error-prone.xml` reports into each module's target directory, so the
# maven-site-collector-plugin can aggregate them into the findings dashboard.
#
# Error Prone is a javac plugin and does not write a report file of its own; its
# diagnostics only go to the compiler output. This script closes that gap:
#
#   1. runs a Maven build (default goal: `compile`) and captures the combined log,
#   2. extracts Error Prone / javac diagnostics from the log,
#   3. groups them per reactor module (longest matching module directory prefix),
#   4. writes <module>/target/error-prone.xml for every module with findings.
#
# Usage (run from the root of the — multi-module — reactor):
#
#   scripts/error-prone-capture.sh                 # runs `mvn compile`
#   scripts/error-prone-capture.sh test-compile    # any Maven goals/args
#   scripts/error-prone-capture.sh --log build.log # convert an existing build log
#
# Afterwards run the collector (the default file name already matches):
#
#   mvn io.github.ralfbattenfeld:maven-site-collector-plugin:<version>:collect
#
# Recognized line formats (Maven prints each compilation error twice — in the
# compilation section and in the failure summary — duplicates are removed):
#
#   [ERROR] /abs/path/Foo.java:[9,19] [MissingOverride] message   (Maven compiler plugin)
#   /abs/path/Foo.java:9: error: [MissingOverride] message        (plain javac)
#
# Notes:
#   * The captured build log is kept at <reactor-root>/target/error-prone-build.log.
#   * Stale `error-prone.xml` reports from previous capture runs are removed, so
#     findings that are gone disappear from the dashboard.
#   * The build's exit status is printed but does not abort the capture — failing
#     builds are exactly where Error Prone ERROR diagnostics are most important.

set -euo pipefail

REPORT_NAME="error-prone.xml"
ROOT="$(pwd)"

MVN_MODE=1
LOG=""
if [ "${1:-}" = "--log" ]; then
  MVN_MODE=0
  LOG="${2:-}"
  if [ -z "$LOG" ] || [ ! -f "$LOG" ]; then
    echo "error: usage: $0 --log <build-log>" >&2
    exit 2
  fi
  if [ "$#" -gt 2 ]; then
    echo "warning: extra arguments are ignored in --log mode" >&2
  fi
else
  if [ "$#" -eq 0 ]; then
    set -- compile
  fi
fi

WORK_LOG="$(mktemp)"
MODULE_LIST="$(mktemp)"
trap 'rm -f "$WORK_LOG" "$MODULE_LIST"' EXIT

BUILD_STATUS=0
if [ "$MVN_MODE" -eq 1 ]; then
  echo ">>> running: mvn $* (log kept at target/error-prone-build.log)"
  set +e
  mvn "$@" 2>&1 | tee "$WORK_LOG"
  BUILD_STATUS="${PIPESTATUS[0]}"
  set -e
  LOG="$WORK_LOG"
  mkdir -p "$ROOT/target"
  cp "$WORK_LOG" "$ROOT/target/error-prone-build.log"
else
  echo ">>> converting existing build log: $LOG"
fi

# Reactor modules = directories containing a pom.xml (excluding build output).
find "$ROOT" -name pom.xml -not -path '*/target/*' -not -path '*/.git/*' -not -path '*/node_modules/*' \
  | sed 's|/pom\.xml$||' | sort > "$MODULE_LIST"

# Remove stale reports from previous capture runs so removed findings disappear.
while IFS= read -r module; do
  rm -f "$module/target/$REPORT_NAME"
done < "$MODULE_LIST"

awk -v modulesfile="$MODULE_LIST" -v report="$REPORT_NAME" '
function esc(s) {
  gsub(/&/, "\\&amp;", s)
  gsub(/</, "\\&lt;", s)
  gsub(/>/, "\\&gt;", s)
  gsub(/"/, "\\&quot;", s)
  return s
}
BEGIN {
  n = 0
  while ((getline line < modulesfile) > 0) { mods[n++] = line }
  close(modulesfile)
  total = 0
  unmatched = 0
  ansi = sprintf("%c", 27) "\\[[0-9;]*[A-Za-z]"
}
{
  gsub(ansi, "")                               # strip ANSI color escapes
  sev = ""
  if (match($0, /^\[(ERROR|WARNING|INFO)\][ \t]*/)) {
    lvl = substr($0, 2, RLENGTH - 3)          # ERROR / WARNING / INFO
    sub(/^\[(ERROR|WARNING|INFO)\][ \t]*/, "")
    sev = (lvl == "ERROR") ? "error" : (lvl == "WARNING") ? "warning" : "note"
  }
  file = ""; ln = 0; col = 0; check = ""; msg = ""; rest = ""; m = ""
  if (match($0, /\.java:\[[0-9]+,[0-9]+\]/)) {
    # Maven compiler plugin format: path:[line,col] [Check] message
    file = substr($0, 1, RSTART + 4)
    m = substr($0, RSTART, RLENGTH)
    mstart = RSTART
    mlen = RLENGTH
    match(m, /\[[0-9]+,[0-9]+\]/)
    lc = substr(m, RSTART + 1, RLENGTH - 2)
    split(lc, lcparts, ",")
    ln = lcparts[1] + 0
    col = lcparts[2] + 0
    rest = substr($0, mstart + mlen)
  } else if (match($0, /\.java:[0-9]+:/)) {
    # Plain javac format: path:line: [severity:] [Check] message
    file = substr($0, 1, RSTART + 4)
    m = substr($0, RSTART, RLENGTH)
    ln = substr(m, 7, length(m) - 7) + 0
    rest = substr($0, RSTART + RLENGTH)
    sub(/^[ \t]*/, "", rest)
    if (match(rest, /^(error|warning|MUST_FIX|SUGGESTION|NOTE):[ \t]*/)) {
      sev = tolower(substr(rest, 1, RLENGTH - 1))
      rest = substr(rest, RSTART + RLENGTH)
    }
  }
  if (file == "") { next }
  sub(/^[ \t]*/, "", rest)
  if (match(rest, /^\[[^]]+\][ \t]*/)) {
    check = substr(rest, 2, RLENGTH - 3)
    rest = substr(rest, RSTART + RLENGTH)
  }
  sub(/[ \t]+$/, "", rest)
  msg = rest
  if (sev == "") { sev = "warning" }

  # Attribute the diagnostic to the module with the longest matching prefix.
  best = ""; bestlen = 0
  for (i = 0; i < n; i++) {
    prefix = mods[i] "/"
    if (substr(file, 1, length(prefix)) == prefix && length(prefix) > bestlen) {
      best = mods[i]; bestlen = length(prefix)
    }
  }
  if (best == "") { unmatched++; next }
  rel = substr(file, bestlen + 1)

  key = rel SUBSEP ln SUBSEP col SUBSEP check SUBSEP msg
  if (key in seen) { next }
  seen[key] = 1

  finding = sprintf("  <finding file=\"%s\" line=\"%d\" column=\"%d\" check=\"%s\" severity=\"%s\" message=\"%s\"/>", \
                    esc(rel), ln, col, esc(check), sev, esc(msg))
  flines[best] = flines[best] finding "\n"
  count[best]++
  total++
}
END {
  for (i = 0; i < n; i++) {
    mod = mods[i]
    if (!(mod in count)) { continue }
    dir = mod "/target"
    system("mkdir -p \"" dir "\"")
    out = dir "/" report
    printf "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" > out
    printf "<error-prone>\n" > out
    printf "%s", flines[mod] > out
    printf "</error-prone>\n" > out
    close(out)
    printf "captured %d finding(s) -> %s\n", count[mod], out
  }
  if (total == 0) {
    print "no Error Prone / javac diagnostics captured"
  }
  if (unmatched > 0) {
    printf "note: %d diagnostic(s) outside any known module directory were ignored\n", unmatched
  }
}
' "$LOG"

if [ "$MVN_MODE" -eq 1 ] && [ "$BUILD_STATUS" -ne 0 ]; then
  echo "note: the Maven build finished with status $BUILD_STATUS (captured diagnostics are still converted)"
fi