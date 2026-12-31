# Testing and Coverage

## Test suites (all runnable offline after fetching smoke assets)

| Suite | Location | Count | Notes |
| --- | --- | --- | --- |
| Library JVM tests | `library/src/test` | 45 | Real host `libtinyasr.so` + real cached models (`JniNativeBridge`, `EngineFileTest`, `LivePipelineTest`, `MultilingualHostTest`, `EngineApiCoverageTest`, catalog/JSON/LID/WAV). |
| Library instrumentation | `library/src/androidTest` | 7 | Real packaged `.so` on API 34 x86_64 emulator: explicit/AUTO transcription, options, codecs (M4A/MP3/OGG/FLAC), URIs, mic capture + live cancel, typed errors. |
| Sample JVM tests | `sample/src/test` | 44 | Pure logic: `RecognitionSettings`, `Transcript`, `DefaultModelRepository` (12 network/storage/bundled tests), JSON parser, `MainController` (11 controller tests with fakes), `VoiceImeController` (9 IME tests with fakes). |
| Sample instrumentation | `sample/src/androidTest` | 37 | Compose UI tests (theme/copy/share/settings/language/info), MainActivity/ViewModel end-to-end with real engine, `AndroidUiStrings`/`AndroidImeStrings`, `VoiceImePanel` full keyboard/pages/language picker, IME registration (`ime list -a -s`) and Compose service binding. |
| Rust | `native` | 15 unit + 4 real-model | Engine wrapper, resampler, event, affinity, JNI migration. |

`tools/run-instrumented-tests.sh` pushes fixtures to `/data/local/tmp/tinyasr` and runs connected tests.

## Measured coverage (merged unit + instrumentation, JaCoCo 0.8.16; Rust llvm-cov)

- Kotlin library: **89.24% line / 68.63% branch / 85.76% method / 80.81% instruction**.
- Sample app: **91.86% line / 74.28% branch / 87.10% method / 90.77% instruction**.
- Rust wrapper (`native/src`): **91.64% line / 91.78% function / 86.82% region**.

Regression floors live in `tools/coverage-policy.json` and are enforced by `python3 tools/coverage_summary.py --gate`. **The 100% target is not yet met**; remaining gaps are primarily Android platform/Compose/IME glue (MediaCodec edge cases, Compose lambdas, MainActivity/IME service callbacks, downloader error races) and are not excluded from reports. New logic was extracted into pure controllers (`MainController` 97% line, `VoiceImeController`, `RecognitionSettings`, repository) specifically to make behaviour testable; continue adding focused tests there.

## Architecture testing rules

- Business logic belongs in pure controllers/domain; Android-only code stays thin (ViewModel/Activity/Service/strings/views).
- No artificial coverage exclusions.
- Run `tools/mutation_check.sh` (targeted mutations: language resolver, installer hash check, Rust event rounding, resampler passthrough).
