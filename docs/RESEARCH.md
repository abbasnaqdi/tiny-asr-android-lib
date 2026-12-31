# Research — TinyASR and Android Integration

Status: Phase 1 research, completed before any production code was written.

## 1. Scope and research questions

We investigated the upstream recognition engine, its runtime assets, its language ecosystem and
every layer needed to ship a production Android library:

1. What exactly is TinyASR, which revision is current, and what does it actually implement?
2. What is its public Rust API and C API, and how do model files (`TZF*`), `tinypar`, `tinylid`
   and Silero VAD work at the byte level?
3. What is the complete, verified multilingual catalog (packs, codes, script variants, LID
   coverage)? Which languages are LID-only? Which packs share codes?
4. How are models hosted, how large are they, what are their checksums and licenses?
5. How should Android integrate the engine: Rust JNI wrapper, upstream C ABI, or another FFI?
6. Which ABIs and CPU SIMD paths are genuinely supported by the source?
7. Why did the previously observed `error[E0463]: can't find crate for std` happen?
8. What are the real memory, threading, lifecycle and streaming semantics?
9. What audio decoding, resampling and capture strategy fits Android without heavy dependencies?
10. What are the JitPack constraints and the reproducible native build strategy?
11. Which testing/coverage tools work in this environment and what are their limits?

## 2. Sources (all accessed 2026-12-30)

Verified through source code or live APIs:

| Source | What was verified |
| --- | --- |
| `https://github.com/dkaraush/tinyasr` at commit `c2e03f26442ab2e4b9e14c3919a85eede2f86d84` (2026-12-29, author date +04:00) | Full source tree (`src/`, `include/`, `Cargo.toml`, `LICENSE`, `README.md`, `web/`), `git log`, local model files in `models/` |
| GitHub REST API `/repos/dkaraush/tinyasr` | Apache-2.0, not archived, 10,507 stars at snapshot; no GitHub Releases published (`/releases` returned `[]`) |
| GitHub issues/PRs snapshot (#108–#131) | Known limitations: issue #127 (open region growth when VAD hears non-speech), #111 (LID with Indic languages), #131 (cross-lingual limits), #108 (file vs session code-switching difference), #128 (web LID→model mapping PR) |
| `https://huggingface.co/api/models/TelegramMessenger/TinyASR` | Repo revision `0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239` (2026-12-29), license `apache-2.0`, 41 runtime files in `models/`, float32 checkpoints, `train/` recipes |
| HF `paths-info/<revision>` | Authoritative LFS SHA-256 and size of every `models/*.gz` runtime asset |
| Local checkout `models/*.tzf.gz`, `tinylid.bin.gz`, `tinypar.tpar.gz`, `silero_vad.onnx.gz` | Parsed every model header with `tools/build_catalog.py`; byte-for-byte decompressed comparison with HF distribution file for `ar.tzf.gz` |
| `docs.jitpack.io/android/`, `docs.jitpack.io/building/` | JitPack builds from a public Git repository; native/NDK/Rust are not guaranteed in the build environment |
| Android SDK/NDK on this host | SDK at `$HOME/Archive/Other/AndroidSDK`; NDK `28.2.13676358` (r28c); platforms 26–37.1; build-tools 34–37; emulator API 34 x86_64 online |
| Rust toolchain on this host | rustup toolchain `stable-x86_64-unknown-linux-gnu` (rustc/cargo 1.101.0 after update; distro `/usr/bin` is 1.97.1) with `aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android` std installed; `cargo-ndk` 4.1.2 |
| Kotlin/Gradle caches on this host | Gradle 9.9.4, AGP 9.5.3, Kotlin 2.5.0, Compose BOM 2026.12.00, material3 1.5.0 |

## 3. Upstream revision and API

Pinned upstream revision: **`c2e03f26442ab2e4b9e14c3919a85eede2f86d84`** (vendored under
`native/third_party/tinyasr/`, unmodified, with `UPSTREAM_REVISION`).

- Crate `tinyasr` v0.1.0, edition 2024, **zero dependencies**, `crate-type = ["rlib", "staticlib"]`,
  features `std` (default) and `c-api`.
- `#![deny(unsafe_code)]` in the engine; `no_std + alloc` supported.
- API/model version constant: `tinyasr::version() == 10` (`tinyasr_version()` in C).
- Commit `39021c5` (2026-12-23) changed recognition to **exactly one language per session/file**.
  Passing no language, a list, or a language the loaded model lacks is an error. Language
  identification is a separate step (`tinylid_detect` / `lid::Model::detect`) before creating a
  session or file transcription.
- C API (`include/tinyasr.h`, `include/tinylid.h`) serializes events as UTF-8 JSON and copies
  model bytes in memory; `tinyasr_load_file`/`tinyasr_set_para_file` stream `.tzf` from disk.
- Rust API used by this project: `Models::load_file`, `Models::set_para_file`,
  `Models::set_threads`, `Models::langs`, `Models::chunk_ms`, `Options`,
  `Session::{new,push,finish,lang}`, `Transcription::{new,push,finish,next,lang,position,duration}`,
  `lid::Model::{from_file,set_vad,set_threads,languages,predict,predict_parallel,speech_ranges,speech,detect,top,restrict}`,
  types `Event::{Commit,Replace,Partial,Eou}`, `Word { text,start,end,join }`.

## 4. Engine architecture (verified in source)

- **Front end** (`src/fbank.rs`): Kaldi log-mel compatible with sherpa-onnx default: 25 ms Povey
  window, 10 ms hop, DC removal, pre-emphasis 0.97, 512-point FFT, 80 mel bins between 20 Hz and
  7600 Hz, `snip_edges=false` with mirrored start, no dither.
- **Encoders** (`src/model.rs`, `src/zapformer.rs`):
  - Zipformer2 causal encoder (default `arch`, TZF3–TZF6 packs and `ar`): 6 stacks, `chunk` 16
    (320 ms) or 32 (640 ms), left context 128 frames.
  - Zapformer (`arch=1`, TZF7 packs): causal 4-stack encoder, `chunk=16` (320 ms), 3 causal
    Conv1d front-end convolutions + ConvNeXt, optional 2-layer causal gated Conv1d decoder
    (`dec_conv2_k`), TDT duration head + optional LSTM decoder.
- **Streaming** (`model::Stream`): 32-frame chunks at 50 Hz with 128-frame left context; carries
  attention key/value caches, nonlinear-attention inputs and convolution tails between chunks.
- **Full-context pass** (`Model::full`, `Model::search`): re-decodes the open sentence with no
  attention mask, beam search (`beam` default 4, 1 = greedy) and optional context biasing
  (`src/context.rs`).
- **Live sessions** (`src/session.rs`): streaming pass gives live tail text; open region is
  re-decoded with full context at pauses and every 0.32 s of new audio (throttled to ~1/3 real
  time); Silero VAD hysteresis from model (`vad_on`/`vad_off`, TZF7 text settings, default
  0.5/0.35, Arabic 0.10/0.06); end-of-turn head (`eou_head.*`) decides sentence ends at 0.24 s and
  0.48 s of silence, otherwise a 3 s pause ends a sentence; without the head 1.6 s. `finish()`
  freezes everything; with `tinypar` it may emit `Event::Replace` formatting paragraphs.
- **File transcription** (`src/file.rs`): chunked `push`/`finish`, pull pieces with `next()`;
  bounded sliding window (~2–3 MiB RAM even for hour-long files); sentences cut at EOU head or 3 s
  silence, max 20 s piece with continuation context.
- **VAD** (`src/vad.rs`): Silero VAD v5/v6 16 kHz branch parsed from ONNX protobuf
  (`src/onnx.rs`): STFT-as-conv, 4 conv layers, LSTM cell (128), linear + sigmoid per 512 samples.
- **Text** (`src/text.rs`): SentencePiece-style `▁` word starts, punctuation sticking, per-language
  writing rules from the model file: full stop, paired quotes, `own` characters, `units`
  (`word`/`char`/`khmer`), `ends`, `trim`. Word timestamps from token frames (40 ms), aligned to
  VAD speech spans; `join` for units without spaces (Chinese characters, Korean jamo/characters,
  Khmer syllables).
- **Paragraphing** (`src/tinypar.rs`): 790 KB TPAR4 int4-g64 transformer (4 layers, d=160)
  inserting `\n` / `\n\n` after ≥300 characters; lookahead up to 4 pieces in file mode.
- **Language identification** (`src/lid/`): Whisper-tiny encoder (80 mels, d=384, 6 heads? verified
  header: 4 layers, FFN 1536, n_mels=80, d=384, heads=6) + attention pooling + linear head; int4
  with fp16 scales per 32 weights; `fast` (real audio rounded to 20 ms) and `exact` (pad to 30 s)
  modes; resamples sample rates in `RATES` to 16 kHz; VAD filtering (`speech_ranges`) keeps speech
  only (pads 200 ms, drops <250 ms, closes after 100 ms silence).
- **Threads** (`src/par.rs`, `src/pool.rs`): optional built-in pool (`set_threads`) started from
  the calling thread and inheriting its CPU affinity on Linux/Android, or host parallel-for;
  identical results for any thread count; default is caller thread only. Upstream recommends
  pinning the calling thread to big cores first.

## 5. Kernel and SIMD support (verified in `src/kernels.rs`)

- aarch64: explicit NEON micro-kernels (`MR=5, NR=16`); runtime selection of `i8mm`+`dotprod`,
  `dotprod`, or NEON (`is_aarch64_feature_detected!`); env override `TINYASR_KERNEL`.
- armv7 (`arm` + Android/Linux): NEON path compiled for `armv7-linux-androideabi` (cfg-gated
  kernels), `MR=2`; env override to `f32`/`scalar` via `TINYASR_KERNEL`/`INT8_DOT`.
- x86_64: integer kernels gated at runtime on AVX, with `#[target_feature]` functions for
  `avx`, `avx2,fma`, `avx512f,avx512bw,avx512dq,avx512vl,avx2,fma`; without AVX (and always for
  float) LLVM auto-vectorizes SSE2. `TINYASR_INT8=0|scalar` overrides. No CPU feature is forced
  globally; no `-C target-feature=+avx2` is needed or used.
- wasm32: SIMD128 / relaxed SIMD (not relevant to Android, verified in web build scripts).
- No external math/allocator crates; no OpenMP/pthread dependency.

## 6. Model format (`TZF*`) — verified by parsing all 38 runtime models

Header: 4-byte magic (`TZF1`..`TZF7`), `u32` config count + (`u16` length `k`, `u32` value),
TZF3+ `u32` text-setting count + (`u16` key, `u16` value) UTF-8 strings, `u32` tensor count +
tensor table (`name`, integer flag for TZF2+, dims, either aligned f32 data or int tensor:
`bits` 4/8, `group`, scale type `st` 0=f32 / 1=f16, padded rows, raw data, scales), then `u32`
string-piece count + pieces. All sizes are validated against the file; corruption returns an
error, never a crash.

- TZF3: languages from `lang.K` + rules (`full_stop`, `quotes`, `own`; Khmer `syllables` flag).
- TZF4: adds `lang_dec.weight` per-language decoder vector (id-ms, tr-az).
- TZF5: `first_block_all=0` (fr-de: block 0 is first language's own, not English).
- TZF6: writing rules `lang.K.units` / `.ends` / `.trim` (zh, pl-cs-sk, hi-mr-ur).
- TZF7: optional VAD thresholds `vad_on`/`vad_off` (ar 0.10/0.06); Zapformer `arch=1` packs.
- Quantization: int4 two-per-byte low nibble first, code `-8..7`, one fp16/f32 scale per group
  (typically 64); int8 per-row for joiner output rows and decoder embeddings.

`tinypar` (`TPAR4`): header includes thresholds `tau_pp`/`tau_nl`, language list, vocab buckets,
int4-g64 embeddings and 4-layer transformer weights.
`tinylid` (`TLID` v1): header `n_mels=80, d=384, heads=6, n_layers=4, n_langs=79`, FFN sizes
`[1536,1536,1536,1536]`, language codes (`code` plus optional NUL-separated close languages),
then quantized tensors.

## 7. Verified language ecosystem

Everything in `catalog/tinyasr-catalog.json` is derived from the model files themselves:

- **38 ASR packs** (`*.tzf.gz`), **100 runtime language codes**, **94 distinct codes**, **73 base
  languages**. 12 packs are Zipformer (11 TZF3–TZF6 plus `ar` TZF7), 26 are Zapformer (TZF7, `arch=1`).
- Script/variant codes: Arabic standard + 11 dialects (`ar-EG`, `ar-Levantine`, `ar-Gulf`, `ar-IQ`,
  `ar-MA`, `ar-DZ`, `ar-TN`, `ar-LY`, `ar-SD`, `ar-YE`, `ar-MR`); Norwegian `no-Bokmål` /
  `no-Nynorsk`; Serbian `sr` (Cyrillic) and `sr_latn` (Latin, underscore in the model file);
  Uzbek `uz-Latn`, `uz-Latin-Russian`, `uz-Cyrl`; Hindi/Marathi `hi`, `hi-Deva`, `mr`, `mr-Deva`;
  Japanese `ja`, `ja-Hira`, `ja-Kana`; Chinese `zh-Hans`, `zh-Hant`; Kurdish `ku-Kurmanji`,
  `ku-Sorani`.
- Shared codes: `en` appears in 5 packs (`en-ru-uk`, `en-es-it-pt`, `en-fa`, `en-km`, `uz`), `fa`
  in 2 (`fa`, `en-fa`), `bn` in 2 (`bn`, `gu-bn-pa-si-or-as`). Canonical default pack mapping:
  `en -> en-ru-uk` (matches the published benchmark size 31.9 MiB and the official web demo),
  `fa -> fa` (dedicated, benchmark 34.2 MiB), `bn -> bn` (dedicated).
- **TinyLID**: 79 output classes = 78 language codes + `other`. 74 codes map onto ASR variants
  (`ckb -> ku-Sorani`, `kmr -> ku-Kurmanji`, `no -> no-Bokmål`, `zh -> zh-Hans`, `uz -> uz-Latn`,
  others identity). **4 LID languages have no ASR model**: `ca`, `ne`, `sw`, `tl`. `other` is the
  model's out-of-domain class. LID cannot distinguish script variants (`zh-Hans` vs `zh-Hant`,
  `uz-*`, `sr` vs `sr_latn`); a default script is returned for Auto and explicit codes select
  variants.
- Upstream README advertises "75 languages and script variants", HF card metadata lists 78
  languages, and `tinylid` has 78 language codes + `other`. **Discrepancy explained**: the ASR
  model files contain 73 base languages / 100 variant codes; the 78 LID languages add 4 LID-only
  languages and split Kurdish into two codes. We report the verified 73/100/78 numbers rather than
  copying a marketing count.
- Code-switching: the models handle some English words inside other languages natively per pack
  comments, but upstream issue #108 reports `en-fa` `tinyasr_file_*` dropping minority-language
  segments while sessions preserve them; #131 reports cross-lingual limits. We do **not** claim
  general code-switching; one language per session/file is the upstream contract.

## 8. Model hosting, sizes, checksums, license

- Canonical host: Hugging Face `TelegramMessenger/TinyASR` at immutable revision
  `0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239`. Distribution URL pattern:
  `https://huggingface.co/TelegramMessenger/TinyASR/resolve/<rev>/models/<file>`.
- **Discrepancy found and resolved**: the upstream Git checkout's local `models/*.gz` differ from
  the HF files in 17 cases by 10–30 bytes (e.g. `ar.tzf.gz` 31,288,207 vs 31,288,180 bytes). The
  decompressed payload is byte-identical (`ar.tzf.gz` raw 47,732,701 bytes, SHA-256
  `9d7104277ee5cb5e…` both sides): the local files carry gzip FNAME/mtime header fields, HF
  re-packaged the same payload without them. The registry therefore uses **HF sizes and HF LFS
  SHA-256** for downloads and the verified raw SHA-256 of the decompressed payload separately.
  `tools/build_catalog.py --check-upstream` passes against the pinned HF revision.
- Sizes: ASR packs 30.11–39.73 MB gzip (34.62–49.85 MB raw, 38 packs total 1,354,486,382 bytes ≈ 1.35 GB gzip);
  `tinylid.bin.gz` 3.88 MB; `tinypar.tpar.gz` 0.71 MB; `silero_vad.onnx.gz` 1.94 MB.
- **License**: upstream repository and models are Apache-2.0 since commit `ded454f` (2026-12-29,
  "License update from GPL-v3 to Apache 2.0"); earlier commits were GPL-3.0. The pinned revision
  is Apache-2.0. Models were trained primarily on YODAS v3 (CC BY 3.0, attribution required);
  Silero VAD is MIT. Upstream commit `8bdecc4` mentions an app-store license exception prior to
  the relicense. Our project uses the Apache-2.0 licensed revision only and records attribution in
  `NOTICE`.

## 9. Why the previous build failed: `error[E0463]: can't find crate for std`

Reproduced and root-caused with a minimal crate:

- `which cargo` → `/usr/bin/cargo`, `which rustc` → `/usr/bin/rustc`. These are distro builds
  whose sysroot is `/usr/lib/rust-1.97`, which contains **only** the host std
  (`x86_64-unknown-linux-gnu`). `/usr/lib/rustlib` does not exist.
- The rustup toolchain at `~/.rustup/toolchains/stable-x86_64-unknown-linux-gnu` (1.101.0)
  has `aarch64-linux-android`, `armv7-linux-androideabi`, `x86_64-linux-android` std installed
  (`rustup target list` confirms), and `~/.cargo/bin/{cargo,rustc}` are rustup shims.
- `PATH` puts `/usr/bin` before `~/.cargo/bin`. `cargo ndk` resolves the linker and rustc through
  PATH; the distro cargo invokes `/usr/bin/rustc`, so `--target aarch64-linux-android` looks for
  `std` in `/usr/lib/rust-1.97/lib/rustlib/aarch64-linux-android`, which is missing.
- Fix (verified): prepend `$HOME/.cargo/bin` to `PATH` (or invoke `~/.cargo/bin/cargo`). Repro
  before fix failed with E0463; after `PATH="$HOME/.cargo/bin:$PATH" cargo ndk -t
  aarch64-linux-android build --release`, a test cdylib built and `file` reported
  `ELF 64-bit LSB shared object, ARM aarch64, …, for Android 21, built by NDK r28c`.
- All build scripts and Gradle tasks in this repo therefore resolve cargo as
  `$CARGO` → `$HOME/.cargo/bin/cargo` → `cargo` and export that bin directory first on `PATH`.

## 10. Native integration alternatives

| Option | Findings | Decision |
| --- | --- | --- |
| Upstream C ABI via JNI in C | C API is JSON-only, copies model bytes (`tinyasr_load`), no file-loading for tinylid, no access to typed events; requires a second C shim and JSON parsing on both sides | Rejected |
| Rust `cdylib` wrapper with JNI | Direct typed Rust API, zero-copy-ish float array access, file-streaming model load (`Models::load_file`), structured event serialization once, one `.so` per ABI | **Selected** |
| UniFFI / Kotlin Native / JNA | Extra toolchains/dependencies, large artifacts, no benefit for a single-engine library | Rejected |
| Compile Kotlin/Native against `staticlib` | Unsupported/experimental for this workload; no NDK-less path; heavy build | Rejected |

The wrapper lives in `native/` and depends on the vendored engine by path with `std` enabled.
The upstream `c-api` feature is not required. JNI glue is tiny (thin functions delegating to a
pure-Rust `engine` module that is unit-testable with `cargo test`).

## 11. JitPack and reproducible distribution

- JitPack does not guarantee Rust, cargo-ndk or an Android NDK. Therefore native shared libraries
  for all ABIs are **built by us and committed** under `library/src/main/jniLibs/<abi>/libtinyasr.so`;
  the Gradle AAR build only packages them. The build is reproducible from the pinned vendored
  source with the scripts in `tools/` (NDK r28c, rustup Rust 1.101.0, `--locked`).
- JitPack builds the public repository at a release tag; `maven-publish` is configured for the
  `library` module so `com.github.<owner>:tinyasr-android:<tag>` resolves.
- The AAR contains `jni/<abi>/libtinyasr.so`, `classes.jar` and Java resources (catalog JSON).
  Consumers need neither Rust nor the NDK.

## 12. Experiments performed

1. Parsed all 38 TZF headers and all component headers (`tools/build_catalog.py`), producing
   `catalog/tinyasr-catalog.json`; verified against HF `paths-info/<rev>` → `UPSTREAM CHECK: OK`.
2. Downloaded HF `ar.tzf.gz`, confirmed gzip difference but identical raw payload SHA-256.
3. Reproduced `E0463` with distro cargo, then built a cdylib for `aarch64-linux-android` after
   PATH fix (see §9).
4. Checked emulator `emulator-5554`: Android 14 (API 34), x86_64, 1080×2400 @420 dpi, CPU flags
   include `avx` and `f16c` (no `avx2`), `/dev/kvm` present.
5. Fetched partial FLEURS test archives (HTTP Range + streaming gzip) to confirm we can extract
   real human speech clips in many languages with ground-truth text without downloading gigabytes.

## 13. Uncertainties and limitations

- No physical ARM device was available in this environment. arm64-v8a and armeabi-v7a will be
  compiled, ELF-verified and inspected, but runtime inference on ARM hardware remains unverified
  and will be reported as such.
- Real-device latency/RTF and peak RSS cannot be measured on target phones here; host x86_64 and
  emulator measurements will be reported with the actual hardware/ABI/Android version.
- Upstream has no tagged releases; the pinned commit is the only reference.
- `tinyasr` has no built-in punctuation post-processing beyond model output; paragraphing is a
  separate optional model (`tinypar`).
- Code-switching is not a supported contract (see §7).
- JitPack build behavior depends on the remote service; local Maven publication and a clean
  consumer build will be verified locally, and JitPack verification depends on the public repo
  being reachable.
