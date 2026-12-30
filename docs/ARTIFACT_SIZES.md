# Artifact and Binary Sizes

Measured by `./build.sh` (`tools/make_dist.py`, `tools/measure-upstream.sh`) for version `1.0.0` on 2026-12-30 (release builds, NDK r28c, rustup 1.96.0). Sizes are uncompressed bytes; MB = 1,000,000 bytes, MiB = 1,048,576 bytes.

## Upstream TinyASR static library (`libtinyasr.a`)

Built from vendored `native/third_party/tinyasr` (commit `c2e03f2`) with `cargo build --release --features c-api` (the upstream engine itself; staticlib).

- **Host x86_64 (JVM tests)**: 26.58 MB (25.35 MiB)
- **Android arm64-v8a**: 26.55 MB (25.32 MiB)
- **Android armeabi-v7a (+NEON)**: 22.21 MB (21.18 MiB)
- **Android x86_64**: 27.30 MB (26.04 MiB)

## Native JNI shared library (`libtinyasr.so` — this project's Rust wrapper + linked engine)

| ABI | Committed `jniLibs` (unstripped) | Packaged in AAR (AGP-stripped) |
| --- | --- | --- |
| Host x86_64 (JVM tests, not packaged) | 1.90 MB (1.81 MiB) | — |
| Android arm64-v8a | 1.57 MB (1.50 MiB) | 1.23 MB (1.18 MiB) |
| Android armeabi-v7a | 1.11 MB (1.06 MiB) | 0.86 MB (0.82 MiB) |
| Android x86_64 | 1.92 MB (1.83 MiB) | 1.70 MB (1.62 MiB) |
| **All 3 ABIs combined** | **4.60 MB (4.38 MiB)** | **3.80 MB (3.62 MiB)** |

## Library artifacts (AAR)

Base AAR (universal, model-free): **2.34 MB (2.23 MiB)**. Outputs are written to `dist/1.0.0/`.

| Artifact | CPU ABIs | Bundled models (assets/models/) | Size |
| --- | --- | --- | --- |
| `tinyasr-android-1.0.0.aar` | all (universal) | — (models downloaded or supplied by the app) | 2.34 MB (2.23 MiB) |
| `tinyasr-android-1.0.0-arm64-v8a.aar` | arm64-v8a | — (models downloaded or supplied by the app) | 1.02 MB (0.98 MiB) |
| `tinyasr-android-1.0.0-armeabi-v7a.aar` | armeabi-v7a | — (models downloaded or supplied by the app) | 0.93 MB (0.89 MiB) |
| `tinyasr-android-1.0.0-x86_64.aar` | x86_64 | — (models downloaded or supplied by the app) | 1.17 MB (1.12 MiB) |
| `tinyasr-android-1.0.0-fa.aar` | all (universal) | fa.tzf.gz, silero_vad.onnx.gz, tinypar.tpar.gz | 40.80 MB (38.91 MiB) |
| `tinyasr-android-1.0.0-en.aar` | all (universal) | en-ru-uk.tzf.gz, silero_vad.onnx.gz, tinypar.tpar.gz | 38.39 MB (36.61 MiB) |
| `tinyasr-android-1.0.0-auto-en-fa.aar` | all (universal) | fa.tzf.gz, en-ru-uk.tzf.gz, silero_vad.onnx.gz, tinylid.bin.gz, tinypar.tpar.gz | 78.08 MB (74.47 MiB) |

Bundled variants are universal (all 3 ABIs). At runtime the library checks `assets/models/<downloadFile>` first and installs the bundled asset offline with SHA-256 verification before any network download; the model-free AAR downloads from the pinned Hugging Face revision or accepts `ModelManager.installFromUrl/installFromFile/…` and `TinyAsrConfig.modelFiles`.

Checksums: `dist/1.0.0/SHA256SUMS`.
