# Security, Privacy and Licensing Design

Status: Phase 3.

## 1. Privacy principles

- **On-device only.** ASR, VAD, TinyLID, paragraphing, resampling and audio decoding run fully
  on the device. No audio, transcript, language guess, timing or usage data is collected,
  persisted or transmitted by the library.
- **No logging of content.** The library logs nothing by default. Error messages may include
  file paths/model ids/exception text but never audio samples or transcript text. The sample app
  logs no transcripts either.
- **Network only for model assets.** The only network requests are HTTPS GETs for the pinned
  Hugging Face model revision (`TelegramMessenger/TinyASR` at
  `0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239`) or an explicitly configured mirror
  (`downloadBaseUrl`). No analytics, no telemetry, no remote configuration.
- **User control.** `ModelManager.delete*`/`clearAll` remove local assets; `networkAllowed =
  false` guarantees offline behavior; consumers can inspect `modelDirectory`.
- **Permissions.** The library never requests permissions. `RECORD_AUDIO` is required only for
  `startListening`; if missing it throws `TinyAsrException.PermissionRequired` before touching
  AudioRecord. `INTERNET` is only needed when models are downloaded (consumer manifest
  requirement documented; library manifest does not declare INTERNET? The library declares no
  permissions, allowing consumers to opt in; the sample declares INTERNET and RECORD_AUDIO.

## 2. Network and download security

- **Immutable source**: URLs embed the HF commit SHA, not `main`. The HTTP client rejects
  non-HTTPS initial URLs and redirect targets except for explicitly configured loopback test hosts
  (`http://127.0.0.1`, `localhost`, `10.0.2.2`); redirects are re-validated per hop (max 5).
  `Range` resume validates the server's `Content-Range` offset and restarts on mismatch.
- **Integrity**: every asset is verified twice:
  1. gzip distribution SHA-256 equals catalog `sha256Gz` (HF LFS OID, pinned).
  2. decompressed payload SHA-256 equals catalog `sha256Raw` and size equals `rawSize`;
     `GZIPInputStream` validates CRC32/length; TZF/TLID/TPAR magic/version validated by Rust
     loader on load.
  Any mismatch: `TinyAsrException.CorruptAsset`; temp files removed; previously installed valid asset is
  never replaced or deleted by a failed download.
- **No code execution**: downloaded bytes are only parsed as data by the Rust parsers (bounds
  checked, no unsafe in engine, `#![deny(unsafe_code)]`). ONNX parser extracts tensor weights
  only; no model runtime executes graphs.
- **Path handling**: asset ids come from the closed catalog (not user input). `installFromFile`
  validates the asset id against the catalog. Final paths are inside `modelDirectory`; temp files
  live under `modelDirectory/.tmp`. Atomic `ATOMIC_MOVE` within the same directory.
- **Resource limits**: download sizes capped by catalog size (+ small tolerance); gzip
  decompression checks raw size expected from catalog while streaming (prevents zip bombs — stop
  as soon as output exceeds `rawSize`); read buffers 64 KiB; progress throttled.
- **HTTP client hygiene**: connect/read timeouts (15 s/60 s), no credential forwarding/cookies,
  redirect limit (5), `HttpURLConnection` instance-per-request, streams closed in `finally`.
  Android cleartext traffic policy remains the app's default (HTTPS used).
- **Custom base URL**: documented as trusted configuration (mirror); tests use loopback server.

## 3. Local data storage

- Models are stored uncompressed in the app's private files directory (`context.filesDir/models`)
  with `<asset>.meta` JSON (asset id, gzip SHA-256, raw SHA-256, HF revision). No world-readable storage.
- Temporary download files under `.tmp/` deleted after success/failure as appropriate; cleanup on
  `clearAll` and app uninstall (app-private).
- `InputStream` transcription of non-WAV formats copies to
  `context.cacheDir/tinyasr-in-<uuid>.tmp` and deletes on decoder close/failure; size guard 4 GiB;
  empty files/streams fail with `TinyAsrException.InvalidInput`.
- No transcript or audio is persisted by the library. The sample app stores results only in
  memory (recreated on process death); no history database.

## 4. Native safety

- Vendored upstream engine: root `#![deny(unsafe_code)]` with contained, host-affinity/pool
  `unsafe` allowances in `src/par.rs` and `src/no_std_runtime.rs`; bounds-checked parsing, corrupt
  model → error (`Model::from_bytes` validates every size).
- Our wrapper: `catch_unwind` at every JNI boundary including the free functions (`panic =
  "unwind"` root profile); null handle checks; array offset/length validation before JNI reads;
  local JNI refs deleted; no panics across FFI; single worker thread ownership plus engine
  exclusivity rules in Kotlin; native handles freed on the worker (cleanup runs off the caller
  thread when active jobs exist); Rust tests cover malformed inputs.
- `libtinyasr.so` is loaded with `System.loadLibrary` from the AAR's own `jniLibs` (standard
  Android loader; app's secure install). No `dlopen` of external paths.
- Memory pressure: model load failure (OOM) cannot be caught from Rust allocator abort cleanly;
  documented mitigation: one pack loaded at a time (~100 MiB), LID only for Auto, no unbounded
  buffers; failure at load surfaces as `TinyAsrException.ModelIncompatible`/`TinyAsrException.Inference` when
  native returns error; hard OOM remains a process-level event (documented limitation).

## 5. Error handling and information disclosure

- Exceptions carry user-actionable context (asset id, path, upstream message) but no audio or
  transcript content. JNI error strings come from upstream static/error messages plus paths.
- No secrets are stored or processed by the library.
- Permission state is checked without requesting; the sample requests RECORD_AUDIO via the
  ActivityResult API and shows a generic error banner when denied (no special denial-forever flow).

## 6. Licensing and attribution

| Component | License | Notes |
| --- | --- | --- |
| Our library/sample/tools/docs | Apache-2.0 | `LICENSE` |
| Upstream `tinyasr` source @ `c2e03f2` | Apache-2.0 | Relicensed from GPL-3.0 at commit `ded454f` (2026-12-29). Earlier GPL revisions are not used. `native/third_party/tinyasr/LICENSE` verbatim |
| Upstream runtime models (38 packs, `tinylid.bin`, `tinypar.tpar`) | Apache-2.0 | Per upstream README at pinned revision |
| Silero VAD (`silero_vad.onnx`) | MIT | https://github.com/snakers4/silero-vad; attribution in NOTICE |
| Training data YODAS v3 | CC BY 3.0 | Attribution: ESPnet YODAS v3, per-source attribution in dataset card (NOTICE) |
| `jni` Rust crate and transitive (`jni-sys`, `cesu8`, `combine`, `thiserror`, `log`, …) | MIT / Apache-2.0 | Pinned Cargo.lock; license table in NOTICE (generated) |
| kotlinx-coroutines | Apache-2.0 | Runtime dependency |
| AndroidX test libraries, JUnit4, Kover/JaCoCo | Apache-2.0 / EPL-2.0 (JUnit) / EPL-2.0 (JaCoCo?) | Test-only, not distributed in AAR; listed in NOTICE |
| Compose BOM, Material3, Activity Compose, Lifecycle (sample) | Apache-2.0 | Sample only |
| Vazirmatn font (if bundled in sample) | OFL-1.1 | License file included with font |
| FLEURS test clips | CC BY 4.0 | Google FLEURS; fetched on demand into `~/.cache/tinyasr-android/samples` (host) or `/data/local/tmp/tinyasr/samples` (device), not committed |

- **NOTICE** lists upstream project & commit, model repository revision, model license, VAD,
  datasets, fonts and test data, plus how to regenerate dependency license info.
- No GPL/LGPL code is copied into the library. FFmpeg is not used.
- `third_party/tinyasr` is kept byte-identical to upstream except an added `UPSTREAM_REVISION`
  marker file; license header retained.

## 7. Threat model summary

| Threat | Mitigation |
| --- | --- |
| Malicious/corrupt model download | Pinned HTTPS URL, dual SHA-256, gzip CRC, magic/bounds validation, atomic install, never execute bytes |
| MITM / mirror tampering | SHA-256 verification against catalog baked into the app; mismatch rejected |
| Zip bomb / oversized download | catalog size limits + streaming raw-size bound |
| Path traversal via model ids | ids resolved only from embedded catalog |
| Use-after-free / double-free native handles | single worker ownership, engine exclusivity (Busy between live and prepare/transcribe/startListening), model-load mutex, cleanup ordering on close, idempotent wrappers, Rust null checks |
| Audio/transcript leakage | no logging, no network upload, on-device inference only |
| Untrusted audio file | platform decoders/sandboxed WAV parser with bounds checks; temp copy in cache; typed errors |
| Crash from native panic | `catch_unwind` at all JNI entries; invalid input rejected before calls |
| Sample app permission abuse | requests only RECORD_AUDIO when user taps record; explains denial |
