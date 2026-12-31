# Artifact and Binary Sizes

Measured by `./build.sh` (`tools/make_dist.py`, `tools/measure-upstream.sh`) for version `1.4.0` on 2026-12-31 (release builds, NDK r28c, rustup 1.101.0, jni 0.22.5). Sizes are uncompressed bytes; MB = 1,000,000 bytes, MiB = 1,048,576 bytes.

## Upstream TinyASR static library (`libtinyasr.a`)

Built from vendored `native/third_party/tinyasr` (commit `c2e03f2`); vendored `native/third_party/tinytranslate` (`7a5531c`) is compiled separately into the same wrapper library with `cargo build --release --features c-api` (the upstream engine itself; staticlib).

- **Host x86_64 (JVM tests)**: 26.58 MB (25.35 MiB)
- **Android arm64-v8a**: 26.55 MB (25.32 MiB)
- **Android armeabi-v7a (+NEON)**: 22.21 MB (21.18 MiB)
- **Android x86_64**: 27.30 MB (26.04 MiB)

## Native JNI shared library (`libtinyasr.so` — this project's Rust wrapper + linked TinyASR and TinyTranslate engines)

| ABI | Committed `jniLibs` (unstripped) | Packaged in AAR (AGP-stripped) |
| --- | --- | --- |
| Host x86_64 (JVM tests, not packaged) | 2.98 MB (2.84 MiB) | — |
| Android arm64-v8a | 2.71 MB (2.58 MiB) | 2.12 MB (2.02 MiB) |
| Android armeabi-v7a | 1.80 MB (1.72 MiB) | 1.38 MB (1.32 MiB) |
| Android x86_64 | 3.01 MB (2.87 MiB) | 2.63 MB (2.51 MiB) |
| **All 3 ABIs combined** | **7.52 MB (7.17 MiB)** | **6.13 MB (5.85 MiB)** |

## Library artifacts (AAR)

Base AAR (universal, model-free): **3.51 MB (3.35 MiB)**. Outputs are written to `dist/1.4.0/`.

| Artifact | CPU ABIs | Bundled models (assets/models/) | Size |
| --- | --- | --- | --- |
| `tinyasr-android-1.4.0.aar` | all (universal) | — (models downloaded or supplied by the app) | 3.51 MB (3.35 MiB) |
| `tinyasr-android-1.4.0-arm64-v8a.aar` | arm64-v8a | — (models downloaded or supplied by the app) | 1.48 MB (1.41 MiB) |
| `tinyasr-android-1.4.0-armeabi-v7a.aar` | armeabi-v7a | — (models downloaded or supplied by the app) | 1.26 MB (1.20 MiB) |
| `tinyasr-android-1.4.0-x86_64.aar` | x86_64 | — (models downloaded or supplied by the app) | 1.59 MB (1.52 MiB) |
| `tinyasr-android-1.4.0-fa.aar` | all (universal) | fa.tzf.gz, silero_vad.onnx.gz, tinypar.tpar.gz | 41.98 MB (40.04 MiB) |
| `tinyasr-android-1.4.0-en.aar` | all (universal) | en-ru-uk.tzf.gz, silero_vad.onnx.gz, tinypar.tpar.gz | 39.57 MB (37.73 MiB) |
| `tinyasr-android-1.4.0-auto-en-fa.aar` | all (universal) | fa.tzf.gz, en-ru-uk.tzf.gz, silero_vad.onnx.gz, tinylid.bin.gz, tinypar.tpar.gz | 79.26 MB (75.59 MiB) |

Bundled variants are universal (all 3 ABIs) and place assets in `assets/models/`; the sample app (`DefaultModelRepository`) installs bundled assets offline with SHA-256 verification before any network download. The library itself performs no downloads or model storage.