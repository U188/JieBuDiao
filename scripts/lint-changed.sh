#!/usr/bin/env bash
# Incremental quality checks for the Android host.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

MODE="${1:---staged}"
if [[ "$MODE" == "--working" ]]; then
  DIFF_CMD=(git diff --name-only --diff-filter=ACMR HEAD)
else
  DIFF_CMD=(git diff --cached --name-only --diff-filter=ACMR)
fi

FILES=()
while IFS= read -r line; do
  [[ -n "$line" && -f "$line" ]] && FILES+=("$line")
done < <("${DIFF_CMD[@]}")

if (( ${#FILES[@]} == 0 )); then
  echo "[lint-changed] No changed files to inspect."
  exit 0
fi

for f in "${FILES[@]}"; do
  if grep -nE '^(<<<<<<< |=======$|>>>>>>> )' "$f" >/dev/null 2>&1; then
    echo "[lint-changed] ERROR: Merge conflict marker found in $f" >&2
    exit 1
  fi
done

if command -v gitleaks >/dev/null 2>&1 && [[ "$MODE" == "--staged" ]]; then
  gitleaks protect --staged --redact --config .gitleaks.toml
fi

KT_FILES=()
for f in "${FILES[@]}"; do
  if [[ "$f" == android/* && "$f" == *.kt ]]; then
    KT_FILES+=("$f")
  fi
done

if (( ${#KT_FILES[@]} > 0 )); then
  echo "[lint-changed] Checking ${#KT_FILES[@]} Kotlin file(s)..."
  if command -v detekt >/dev/null 2>&1; then
    INPUT=$(IFS=,; echo "${KT_FILES[*]}")
    detekt --config android/detekt.yml --build-upon-default-config --input "$INPUT"
  fi
  for f in "${KT_FILES[@]}"; do
    if ! awk '
      function brace_delta(s,    n, c, i) {
        n = 0
        for (i = 1; i <= length(s); i++) {
          c = substr(s, i, 1)
          if (c == "{") n++
          else if (c == "}") n--
        }
        return n
      }
      {
        if ($0 ~ /val[ \t]+[A-Za-z_][A-Za-z0-9_]*[ \t]*=[ \t]*rememberCoroutineScope\(\)/) {
          v = $0
          sub(/.*val[ \t]+/, "", v)
          sub(/[ \t]*=.*/, "", v)
          scopevars[v] = 1
        }
        if (!inblock) {
          for (v in scopevars) {
            if ($0 ~ ("(^|[^A-Za-z0-9_.])" v "[ \t]*\\.[ \t]*launch[ \t]*\\{")) {
              inblock = 1
              depth = brace_delta($0)
              break
            }
          }
          if (!inblock) next
        } else {
          depth += brace_delta($0)
        }
        if ($0 ~ /withContext\(Dispatchers\.IO\)|\.(fetch|list|listBoard|search|detail|download|upload|suggestions|login|load)\(|MacCMS\.|openConnection\(|OkHttpClient/) {
          print FILENAME ":" FNR ":ERROR: rememberCoroutineScope launch performs network/IO work directly; move it to a ViewModelScope: " $0
          bad = 1
        }
        if (inblock && depth <= 0) inblock = 0
      }
      END { exit bad }
    ' "$f"; then
      echo "[lint-changed] ERROR: composable-scope network launch found in $f" >&2
      exit 1
    fi
  done
fi

echo "[lint-changed] All Android checks passed."