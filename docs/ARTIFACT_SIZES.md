# Artifact and Binary Sizes

Measured by `./build.sh` (`tools/make_dist.py`, `tools/measure-upstream.sh`) for version `1.3.0` on 2026-12-31 (release builds, NDK r28c, rustup 1.101.0, jni 0.22.5). Sizes are uncompressed bytes; MB = 1,000,000 bytes, MiB = 1,048,576 bytes.

## Upstream TinyASR static library (`libtinyasr.a`)

Built from vendored `native/third_party/tinyasr` (commit `c2e03f2`) with `cargo build --release --features c-api` (the upstream engine itself; staticlib).

- **Host x86_64 (JVM tests)**: 26.58 MB (25.35 MiB)
- **Android arm64-v8a**: 26.55 MB (25.32 MiB)
- **Android armeabi-v7a (+NEON)**: 22.21 MB (21.18 MiB)
- **Android x86_64**: 27.30 MB (26.04 MiB)

## Native JNI shared library (`libtinyasr.so` — this project's Rust wrapper + linked engine)

| ABI | Committed `jniLibs` (unstripped) | Packaged in AAR (AGP-stripped) |
| --- | --- | --- |
| Host x86_64 (JVM tests, not packaged) | 2.11 MB (2.01 MiB) | — |
| Android arm64-v8a | 1.82 MB (1.73 MiB) | 1.38 MB (1.32 MiB) |
| Android armeabi-v7a | 1.27 MB (1.21 MiB) | 0.95 MB (0.91 MiB) |
| Android x86_64 | 2.14 MB (2.04 MiB) | 1.85 MB (1.76 MiB) |
| **All 3 ABIs combined** | **5.23 MB (4.99 MiB)** | **4.18 MB (3.99 MiB)** |

## Library artifacts (AAR)

Base AAR (universal, model-free): **2.44 MB (2.32 MiB)**. Outputs are written to `dist/1.3.0/`.

| Artifact | CPU ABIs | Bundled models (assets/models/) | Size |
| --- | --- | --- | --- |
| `tinyasr-android-1.3.0.aar` | all (universal) | — (models downloaded or supplied by the app) | 2.44 MB (2.32 MiB) |
| `tinyasr-android-1.3.0-arm64-v8a.aar` | arm64-v8a | — (models downloaded or supplied by the app) | 1.02 MB (0.97 MiB) |
| `tinyasr-android-1.3.0-armeabi-v7a.aar` | armeabi-v7a | — (models downloaded or supplied by the app) | 0.92 MB (0.87 MiB) |
| `tinyasr-android-1.3.0-x86_64.aar` | x86_64 | — (models downloaded or supplied by the app) | 1.17 MB (1.11 MiB) |
| `tinyasr-android-1.3.0-fa.aar` | all (universal) | fa.tzf.gz, silero_vad.onnx.gz, tinypar.tpar.gz | 40.90 MB (39.01 MiB) |
| `tinyasr-android-1.3.0-en.aar` | all (universal) | en-ru-uk.tzf.gz, silero_vad.onnx.gz, tinypar.tpar.gz | 38.49 MB (36.71 MiB) |
| `tinyasr-android-1.3.0-auto-en-fa.aar` | all (universal) | fa.tzf.gz, en-ru-uk.tzf.gz, silero_vad.onnx.gz, tinylid.bin.gz, tinypar.tpar.gz | 78.18 MB (74.56 MiB) |

Bundled variants are universal (all 3 ABIs) and place assets in `assets/models/`; the sample app (`DefaultModelRepository`) installs bundled assets offline with SHA-256 verification before any network download. The library itself performs no downloads or model storage.