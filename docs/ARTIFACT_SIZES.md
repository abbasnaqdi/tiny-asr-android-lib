# Artifact and Binary Sizes

Measured by `./build.sh` (`tools/make_dist.py`, `tools/measure-upstream.sh`) for version `1.10.0` on 2026-12-31 (release builds, NDK r28c, rustup 1.101.0, jni 0.22.5). Sizes are uncompressed bytes; MB = 1,000,000 bytes, MiB = 1,048,576 bytes.

## Upstream TinyASR static library (`libtinyasr.a`)

Built from vendored `native/third_party/tinyasr` (commit `c2e03f2`) with `cargo build --release --features c-api` (the upstream engine itself; staticlib).

- **Host x86_64 (JVM tests)**: 26.58 MB (25.35 MiB)
- **Android arm64-v8a**: 26.55 MB (25.32 MiB)
- **Android armeabi-v7a (+NEON)**: 22.21 MB (21.18 MiB)
- **Android x86_64**: 27.30 MB (26.04 MiB)

## Native JNI shared library (`libtinyasr.so` — this project's Rust wrapper + linked engine)

| ABI | Committed `jniLibs` (unstripped) | Packaged in AAR (AGP-stripped) |
| --- | --- | --- |
| Host x86_64 (JVM tests, not packaged) | 2.98 MB (2.84 MiB) | — |
| Android arm64-v8a | 2.71 MB (2.58 MiB) | 2.12 MB (2.03 MiB) |
| Android armeabi-v7a | 1.80 MB (1.72 MiB) | 1.38 MB (1.32 MiB) |
| Android x86_64 | 3.01 MB (2.87 MiB) | 2.63 MB (2.51 MiB) |
| **All 3 ABIs combined** | **7.52 MB (7.17 MiB)** | **6.13 MB (5.85 MiB)** |

## Library artifacts (AAR)

Base AAR (universal, model-free): **3.54 MB (3.37 MiB)**. Outputs are written to `dist/1.10.0/`.

| Artifact | CPU ABIs | Bundled models (assets/models/) | Size |
| --- | --- | --- | --- |
| `tinyasr-android-1.10.0.aar` | all (universal) | — (models downloaded or supplied by the app) | 3.54 MB (3.37 MiB) |
| `tinyasr-android-1.10.0-arm64-v8a.aar` | arm64-v8a | — (models downloaded or supplied by the app) | 1.50 MB (1.44 MiB) |
| `tinyasr-android-1.10.0-armeabi-v7a.aar` | armeabi-v7a | — (models downloaded or supplied by the app) | 1.28 MB (1.22 MiB) |
| `tinyasr-android-1.10.0-x86_64.aar` | x86_64 | — (models downloaded or supplied by the app) | 1.61 MB (1.54 MiB) |
| `tinyasr-android-1.10.0-fa.aar` | all (universal) | fa.tzf.gz, silero_vad.onnx.gz, tinypar.tpar.gz | 42.00 MB (40.06 MiB) |
| `tinyasr-android-1.10.0-en.aar` | all (universal) | en-ru-uk.tzf.gz, silero_vad.onnx.gz, tinypar.tpar.gz | 39.59 MB (37.75 MiB) |
| `tinyasr-android-1.10.0-auto-en-fa.aar` | all (universal) | fa.tzf.gz, en-ru-uk.tzf.gz, silero_vad.onnx.gz, tinylid.bin.gz, tinypar.tpar.gz | 79.28 MB (75.61 MiB) |

Bundled variants are universal (all 3 ABIs) and place assets in `assets/models/`; the sample app (`DefaultModelRepository`) installs bundled assets offline with SHA-256 verification before any network download. The library itself performs no downloads or model storage.