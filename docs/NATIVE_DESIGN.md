# Native Layer Design

Status: Phase 3.

## 1. Crate and build artifacts

- Location: `native/`. Package `tinyasr-jni`, `[lib] name = "tinyasr"`, `crate-type =
  ["cdylib", "rlib"]` (`rlib` so `cargo test` can test the engine module; the cdylib produces
  `libtinyasr.so`).
- Path dependency: `tinyasr = { path = "third_party/tinyasr" }` (vendored upstream, unmodified,
  std feature default). Root profile controls `panic = "unwind"` so `catch_unwind` guards JNI
  boundaries; upstream's package `[profile.release]` (`panic = "abort"`, lto thin) does not apply
  because it is not the workspace root. Our profile: `opt-level = 3`, `lto = "thin"`,
  `codegen-units = 1`, `strip = "symbols"`? Keep exported JNI symbols: strip debuginfo only
  (`strip = "debuginfo"`), `panic = "unwind"`.
- Dependencies: `jni = "0.22.5"` (MIT/Apache-2.0) — pinned with `Cargo.lock`. No other runtime deps.
  Exports accept FFI-safe `EnvUnowned`, upgrade inside a panic-catching closure via
  `with_env(|env| ...)` and flatten errors/panics back to the string sentinel protocol.
- Features/targets:
  - Android: `cargo ndk -t arm64-v8a -t armeabi-v7a -t x86_64 -o <jniLibs dir> build --release --locked`
    with NDK r28c, API level 26 (minSdk).
  - Host Linux: `cargo build --release --locked` → `native/target/release/libtinyasr.so` for JVM
    tests.
- Upstream `no_std` not used (we need `std` for `Models::load_file`, `lid::Model::from_file`,
  threads, `Instant`).

## 2. Module structure

```
src/lib.rs       mod engine; mod event; mod resample; mod affinity; mod jni_api;
                 JNI exports (prefix Java_com_tinyasr_android_internal_JniNativeBridge_)
src/engine.rs    safe-ish handle layer around upstream types; functions:
                   load_models(asr, vad, para: Option) -> Result<ModelsBox, String>
                   session_new(models, lang, beam, low_cpu, hints) -> Result<SessionBox, String>
                   session_push/finish -> Vec<u8> events JSON
                   file_new/push/finish/next/position/duration
                   lid_load(path, vad) -> LidBox; lid_detect/speech_seconds/predict/languages
                 ModelsBox owns Models + keeps it at a stable heap address; Session/File hold
                 a raw pointer to it (documented invariant: Kotlin guarantees lifetime).
src/event.rs     events_json(&[Event]) -> String mirroring upstream `ffi.rs` formatting
                 (0.00 / 0.000 fixed rounding, escaping, join field only when true).
src/resample.rs  streaming polyphase sinc resampler (pure Rust, tests).
src/affinity.rs  big-core detection (/sys/devices/system/cpu/cpu*/cpu_capacity ≥ 90% max) and
                 sched_setaffinity via libc FFI (declared locally; no libc crate needed).
```

## 3. JNI surface (`com.tinyasr.android.internal.NativeBridge`)

All methods static; Kotlin `NativeBridge` is an interface with `JniNativeBridge` object calling
these. Every exported function (including the `Free` exports) wraps its body in `catch_unwind`; panics
return an error marker instead of aborting. Local JNI references for phrase arrays and returned
arrays are deleted after use. No Java exceptions are thrown from Rust.

| Kotlin external fun | Returns | Semantics |
| --- | --- | --- |
| `nativeVersion()` | Int | upstream `version()` (10) |
| `nativeAvailableAbis()`? | — | not needed; JVM `os.arch`/`Build.SUPPORTED_ABIS` in Kotlin |
| `nativePinCurrentThreadToBigCores()` | Int | pins current thread; returns big core count (0 unknown) |
| `nativeLoadModels(asrPath, vadPath, paraPath: String?, threads: Int)` | Long | 0 on failure; error in `nativeLastError()`? Better: return negative? |
| `nativeModelsLanguages(handle)` | Array<String> | model codes from file |
| `nativeModelsChunkMs(handle)` | Int | chunk ms |
| `nativeFreeModels(handle)` | Unit | frees |
| `nativeSessionNew(models, lang, beam, lowCpu, title?, description?, caption?, boost)` | Long | 0 on error |
| `nativeSessionPush(session, pcm: FloatArray, offset, count)` | String | events JSON |
| `nativeSessionFinish(session)` | String | events JSON |
| `nativeSessionLang(session)` | String? | canonical code |
| `nativeSessionFree(session)` | Unit | |
| `nativeFileNew(models, lang, beam, hints…)` | Long | |
| `nativeFilePush(file, pcm, offset, count)` | Unit | |
| `nativeFileFinish(file)` | Unit | |
| `nativeFileNext(file)` | String? | words JSON or null |
| `nativeFilePosition(file)` | Float | seconds |
| `nativeFileDuration(file)` | Float | seconds |
| `nativeFileFree(file)` | Unit | |
| `nativeLidLoad(path, vadPath, threads)` | Long | copies VAD bytes from file into `set_vad` |
| `nativeLidLanguages(lid)` | Array<String> | |
| `nativeLidDetect(lid, pcm, offset, count)` | String? | `"code\tp"` or null |
| `nativeLidSpeechSeconds(lid, pcm, offset, count)` | Double | VAD speech duration |
| `nativeLidPredict(lid, pcm, offset, count)` | FloatArray | probabilities (for advanced/diagnostics) |
| `nativeLidFree(lid)` | Unit | |
| `nativeResamplerNew(sourceRate)` | Long | 0 invalid |
| `nativeResamplerProcess(handle, pcm, offset, count, eof)` | FloatArray | output chunk |
| `nativeResamplerFree(handle)` | Unit | |

**Error channel**: functions that create objects (load/session/file/lid/resampler) return `0` on
failure and store a thread-local last-error string; Kotlin calls `nativeLastError()` immediately
on the same worker thread. Alternatively encode errors as negative handle with string out-param.
Chosen: `nativeLastError()` thread-local (simple, no out-params), cleared on each call.

**Array copies**: `FloatArray` read via `JNIEnv::get_float_array_region` into a reusable Rust
buffer (per call Vec). Offsets/length validated (clamp/reject negative; Kotlin passes exact).
Events returned as `JNIEnv::new_string`; null when no events? Return `""` for empty array to
avoid nullable strings (JSON `"[]"` simpler: parser handles empty quickly).

## 4. Handle semantics and ownership invariants

Kotlin `NativeWorker` guarantees:
1. All native calls run on the engine's single worker thread; no concurrent use of any handle.
2. A `Models` handle is never freed while any `Session`, `File` or `Lid` derived from it is
   alive: engine operations are mutually exclusive (live vs prepare/transcribe/startListening
   throw `TinyAsrException.Busy`; `ensureLoaded`/`ensureLidLoaded` are serialized by a load mutex),
   and `ensureLoaded` frees the old handle only after the new one loads when no other operation
   exists. `close()` cancels sessions/files first and frees models on the worker afterwards.
3. Each handle freed exactly once; handles are freed on the worker and further calls on closed
   wrappers throw before reaching JNI.
4. Raw pointer `&'static Models` stored in Session/File is valid under (1)+(2). Rust checks
   null; it cannot validate use-after-free (same as upstream C API contract).

Panic safety: `catch_unwind` around all JNI bodies. A panic in a session may leave upstream
session state inconsistent; the wrapper marks the handle as poisoned? Not needed in practice;
return error string `"native panic: …"` → Kotlin `TinyAsrException.Inference`; Kotlin closes handles.

## 5. Event serialization

Schema identical to upstream `ffi.rs::events_json`:
```
[{"type":"commit","words":[{"text":"Hello,","start":0.52,"end":0.90,"join":true}]},
 {"type":"replace","words":[...]},
 {"type":"partial","open":[...],"tail":[...]},
 {"type":"eou","at":3.10,"p":0.930}]
```
- Strings escaped: `"`→`\"`, `\`→`\\`, `\n`→`\n`, control chars <0x20 → `\u00xx`; UTF-8
  emitted as-is (JNI NewStringUTF expects modified UTF-8: NUL and supplementary characters need
  care; `jni` crate `new_string` encodes Rust `&str` to CESU-8/modified UTF-8 correctly).
- Floats formatted with fixed 2 (start/end/at) or 3 (p) decimals, non-finite → 0.00/0.000
  (same as upstream). Kotlin parser parses floats with `toFloat`.

## 6. LID handling details

- `nativeLidLoad`: `lid::Model::from_file(path)`, then read VAD bytes (`std::fs::read`),
  `model.set_vad(&vad)`, `model.set_threads(threads)`.
- `nativeLidDetect`: `model.detect(&pcm, &[])` (`candidates` empty = every LID language) →
  `Some((lang, p))` encoded `"lang\t{:.4}"`; null if no speech/no candidates.
- `nativeLidSpeechSeconds`: `speech_ranges` → sum lengths / 16000.0 (0.0 if no VAD).
- `nativeLidPredict`: `predict_parallel(&pcm, Mode::Fast)` (16k input required).
- Context hints: `Session::set_context(&[(title,2.0),(caption,1.3),(description,1.0)], score)`
  when any non-blank; `set_context_phrases(&phrases, score)`; precedence: phrases applied last if
  provided? Upstream uses one graph; if phrases non-empty use phrases (documented), else raw-text
  sources.

## 7. Resampler design

- Constants: `OUT_RATE = 16000`, `HALF = 16` taps each side, Kaiser window β=8.0, cutoff
  `0.9 * min(1.0, 16000/src)` normalized to Nyquist.
- For each output sample `n` at input position `x = n * src / 16000.0`, sum input[k] *
  h(x - k) for k in floor(x)-HALF+1 ..= floor(x)+HALF, normalizing h to sum 1 (compute weights
  per output; performance ~6M ops/s audio at 48k — acceptable given ~4.8M input samples/100s
  audio, ~300M ops per 100s ≈ <0.2s on device; fine). Optimize with precomputed 512-phase table
  per rational rate? Simplicity first: compute sin/cos in table of 1024 fractional phases
  (linear interp) → fast and deterministic. `sin` via `f32::sin` build table lazily in struct.
- Streaming state: `history: Vec<f32>` (last 2*HALF inputs), `pos: f64` absolute input position,
  `total_out`. `process(chunk, eof)`: append chunk to working buffer; produce outputs while
  `x + HALF <= history_len + chunk_len` (or until end with zero padding if eof); keep tail
  ≥ 2*HALF samples. Input rate range 4000..=192000 else error.
- Unit tests: passthrough 16k; 8k→16k doubles length; 48k sine 1 kHz amplitude/phase; 48k
  20 kHz tone suppressed >40 dB; chunk-boundary continuity equals one-shot result; eof flush
  length ≈ round(n*16000/rate).

## 8. CPU affinity

- `pin_to_big_cores()`: enumerate `/sys/devices/system/cpu/cpuN/cpu_capacity`; if none readable
  (desktop, emulator) return 0; max capacity; set of cores with `cap*10 >= max*9`; call
  `sched_setaffinity(0, sizeof(cpu_set_t), &set)` via libc `extern "C"` (aarch64/x86_64/arm
  `cpu_set_t` is 128 bytes; build it as `[u64; 16]` with bitmask; `sched_setaffinity` accepts
  size of set; use 128 bytes). Return count. Failure → 0 (threads auto falls back to 1).
- Called by Kotlin worker runnable at start when `Threading.Auto`; result passed to
  `set_threads(max(1,count))`. Fixed(n) clamps 1..availableProcessors, calls `set_threads(n)`.

## 9. Build flags

- NDK r28c clang via cargo-ndk; target API 26.
- `RUSTFLAGS="-C target-feature=+neon"`? Android armv7: Rust target `armv7-linux-androideabi`
  enables `v7,thumb2,...` and NEON? Verify at build; upstream arm cfg kernels require NEON
  intrinsics compile — check whether target features include neon; if not, add
  `-C target-feature=+neon` for armv7 only (Android ABI armv7 devices used for modern Android
  minSdk 26 practically all support NEON; document). We will verify compile and ELF.
- No `-C target-cpu=native`; x86 runtime dispatch handled by upstream.
- Strip debuginfo (`strip = "debuginfo"`), keep exported dynamic symbols (`Java_*`, plus Rust
  internals hidden? cdylib exports only `#[no_mangle]` JNI functions + std allocator symbols).
- Reproducibility: `--locked`, pinned toolchain documented, vendored source.

## 10. Error mapping (Rust string → Kotlin type)

| Source | Example | Kotlin exception |
| --- | --- | --- |
| load missing file | `asr file: cannot read` | `TinyAsrException.ModelMissing`/`TinyAsrException.ModelIncompatible` |
| parse errors | `not a tinyasr model file`, `model file: truncated`, `model file: …` | `TinyAsrException.ModelIncompatible` |
| vad parse | `silero_vad.onnx: …` | `TinyAsrException.ModelIncompatible` |
| session language | `this model does not have the language given: …` | `TinyAsrException.UnsupportedLanguage` |
| session/file new null | `no language given` | `TinyAsrException.InvalidInput`/`TinyAsrException.UnsupportedLanguage` |
| native panic | `native panic: …` | `TinyAsrException.Inference` |
| JNI library missing | `UnsatisfiedLinkError` | `TinyAsrException.NativeLoad` / `TinyAsrException.UnsupportedAbi` |
