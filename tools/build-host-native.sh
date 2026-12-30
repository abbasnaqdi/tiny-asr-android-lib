#!/usr/bin/env bash
# Build the host (x86_64 Linux) libtinyasr.so used by JVM unit tests.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CARGO="${CARGO:-$HOME/.cargo/bin/cargo}"
if [ ! -x "$CARGO" ]; then CARGO="$(command -v cargo)"; fi
export PATH="$(dirname "$CARGO"):$PATH"
"$CARGO" build --release --locked --manifest-path "$ROOT/native/Cargo.toml"
ls -lh "$ROOT/native/target/release/libtinyasr.so"
