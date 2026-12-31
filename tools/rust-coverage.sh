#!/usr/bin/env bash
# Rust wrapper coverage (native/src only): cargo unit + real-model integration tests, plus the
# JVM JNI tests run against an instrumented cdylib; merged with llvm-profdata/llvm-cov.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CARGO="${CARGO:-$HOME/.cargo/bin/cargo}"
[ -x "$CARGO" ] || CARGO="$(command -v cargo)"
export PATH="$(dirname "$CARGO"):$PATH"
export TINYASR_TEST_ASSETS="${TINYASR_TEST_ASSETS:-$HOME/.cache/tinyasr-android}"
TC=/tmp/tinyasr-rust-cov
PROF=/tmp/tinyasr-rust-prof
rm -rf "$TC" "$PROF"; mkdir -p "$PROF"
SYSROOT="$(rustc --print sysroot)"
BIN="$SYSROOT/lib/rustlib/x86_64-unknown-linux-gnu/bin"
[ -x "$BIN/llvm-cov" ] || { echo "llvm-tools-preview missing: rustup component add llvm-tools-preview" >&2; exit 1; }
cd "$ROOT/native"
export CARGO_PROFILE_RELEASE_LTO=false
CARGO_TARGET_DIR="$TC" RUSTFLAGS="-C instrument-coverage" LLVM_PROFILE_FILE="$PROF/cargo-%p-%m.profraw" \
  cargo test --release --locked -- --include-ignored >/tmp/tinyasr-rust-test.log 2>&1 || { tail -40 /tmp/tinyasr-rust-test.log; exit 1; }
CARGO_TARGET_DIR="$TC" RUSTFLAGS="-C instrument-coverage" cargo build --release --locked --lib >/tmp/tinyasr-rust-build.log 2>&1
LIB="$ROOT/native/target/release/libtinyasr.so"
BACKUP=/tmp/tinyasr-host-lib-backup.so
restore() { if [ -f "$BACKUP" ]; then cp "$BACKUP" "$LIB"; rm -f "$BACKUP"; fi; }
trap restore EXIT
cp "$LIB" "$BACKUP"
cp "$TC/release/libtinyasr.so" "$LIB"
cd "$ROOT"
LLVM_PROFILE_FILE="$PROF/jvm-%p-%m.profraw" ./gradlew :library:testDebugUnitTest -x buildHostNative --rerun-tasks \
  --tests "com.tinyasr.android.NativeBridgeTest" --tests "com.tinyasr.android.EngineFileTest" --tests "com.tinyasr.android.TranslateIntegrationTest" --console=plain >/tmp/tinyasr-rust-jvm.log 2>&1 || {
    echo "JVM JNI tests under instrumented library failed; see /tmp/tinyasr-rust-jvm.log" >&2; restore; exit 1; }
restore
"$BIN/llvm-profdata" merge -sparse "$PROF"/*.profraw -o "$PROF/merged.profdata"
OBJS=$(find "$TC/release" -type f -executable \( -name 'tinyasr-*' -o -name 'engine_models-*' \) | tr '\n' ' ')
OBJS="$OBJS $TC/release/libtinyasr.so"
OUT="$ROOT/build/reports/coverage"
mkdir -p "$OUT"
"$BIN/llvm-cov" export $OBJS -instr-profile="$PROF/merged.profdata" \
  --ignore-filename-regex='third_party/|\.cargo|rustc|/tests/' > "$OUT/rust-coverage.json" 2>/tmp/tinyasr-llvmcov.err || true
"$BIN/llvm-cov" report $OBJS -instr-profile="$PROF/merged.profdata" \
  --ignore-filename-regex='third_party/|\.cargo|rustc|/tests/' > "$OUT/rust-coverage.txt"
python3 - "$OUT/rust-coverage.json" "$OUT/rust-summary.json" <<'PY'
import json,sys
data=json.load(open(sys.argv[1]))
tot={"lines":{"count":0,"covered":0},"functions":{"count":0,"covered":0},"regions":{"count":0,"covered":0}}
for d in data.get("data",[]):
    for t in d.get("totals",{}).items():
        k,v=t
        if k in tot:
            tot[k]["count"]+=v.get("count",0); tot[k]["covered"]+=v.get("covered",0)
names={"lines":"line","functions":"function","regions":"region"}
out={}
for k,v in tot.items():
    out[names[k]]={"percent": round(100*v["covered"]/max(1,v["count"]),2), "covered": v["covered"], "total": v["count"]}
json.dump(out, open(sys.argv[2],"w"), indent=1)
print(out)
PY
cat "$OUT/rust-coverage.txt"
rm -rf "$TC" "$PROF"
