#!/usr/bin/env bash
# Targeted mutation checks: apply a source mutation, assert tests fail, restore.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
export PATH="$HOME/.cargo/bin:$PATH"
failed=0

mutate_and_check() {
  local name="$1" file="$2" old="$3" new="$4" cmd="$5" backup
  backup="$(mktemp)"
  cp "$file" "$backup"
  python3 - "$file" "$old" "$new" <<'PY'
import sys
p, old, new = sys.argv[1], sys.argv[2], sys.argv[3]
s = open(p).read()
assert old in s, f"mutation target not found in {p}"
open(p, "w").write(s.replace(old, new, 1))
PY
  if bash -c "$cmd" >/tmp/tinyasr-mutant.log 2>&1; then
    echo "SURVIVED: $name (tests passed under mutation)"
    failed=1
  else
    echo "KILLED:   $name (tests failed as expected)"
  fi
  cp "$backup" "$file"; rm -f "$backup"
}

mutate_and_check "Kotlin resolver _/- equivalence" \
  library/src/main/kotlin/com/tinyasr/android/internal/LanguageResolver.kt \
  "if ((x == '-' || x == '_') && (y == '-' || y == '_')) continue" \
  "if (false) continue" \
  "./gradlew :library:testDebugUnitTest --tests com.tinyasr.android.CatalogTest --console=plain"

mutate_and_check "Kotlin installer raw SHA check inverted" \
  sample/src/main/kotlin/com/tinyasr/sample/data/model/ModelInstaller.kt \
  "if (!rawSha.equals(asset.sha256Raw, ignoreCase = true)) {" \
  "if (rawSha.equals(asset.sha256Raw, ignoreCase = true)) {" \
  "./gradlew :sample:testDebugUnitTest --tests com.tinyasr.sample.data.model.DefaultModelRepositoryTest --console=plain"

mutate_and_check "Rust event rounding" \
  native/src/event.rs \
  "let scaled = (n.abs() + 0.5) as u64;" \
  "let scaled = (n.abs() + 0.4) as u64;" \
  "cd native && cargo test --locked --lib"

mutate_and_check "Rust resampler 16k passthrough" \
  native/src/resample.rs \
  "            return input.to_vec();" \
  "            return Vec::new();" \
  "cd native && cargo test --locked --lib"

[ "$failed" -eq 0 ] && echo "MUTATION CHECK OK (all mutants killed)" || { echo "MUTATION CHECK FAILED"; exit 1; }
