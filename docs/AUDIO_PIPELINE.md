# Audio Pipeline Design

Status: Phase 3.

## 1. Inputs and format contract

- TinyASR requires **mono float32 PCM at 16 kHz, samples in [-1, 1]**, fed in arbitrary chunk
  sizes (`Session::push`, `Transcription::push`). Internally it frames 640-sample (40 ms) frames
  and 512-sample VAD chunks.
- Sources:
  - Microphone: `AudioRecord`, 16 kHz mono PCM16 preferred. If the device refuses 16 kHz, capture
    at its native rate and resample with the Rust resampler.
  - File: `android.net.Uri`/`File`/`InputStream` decoded to mono float at source rate, resampled
    to 16 kHz.
- No normalization/gain is applied (upstream expects the raw microphone scale; clipping only
  avoided by converting PCM16 `short / 32768f`).

## 2. File decoding

### 2.1 Selection

1. If `InputStream`: copy to `<cacheDir>/tinyasr-in-<uuid>.tmp` streaming with a 64 KiB buffer and
   maximum size guard (e.g. 4 GiB) so MediaExtractor can seek; delete in `finally`.
2. `Uri`/`File`: obtain a seekable source. For `file://` use `File`; for `content://` open
   `ContentResolver.openFileDescriptor` → `MediaExtractor.setDataSource(fd)`; for `File` use
   `setDataSource(path)`.
3. If file extension is `.wav`/`.wave` OR header starts with `RIFF....WAVE`, use `WavDecoder`
   (pure Kotlin, testable on JVM); otherwise `MediaCodecDecoder`.

### 2.2 WAV decoder (`WavDecoder`)

Supports RIFF/WAVE little-endian only:
- `fmt ` chunk: PCM (format 1) 8-bit unsigned, 16/24/32-bit signed LE; IEEE float (format 3)
  32/64-bit; `WAVE_FORMAT_EXTENSIBLE` (0xFFFE) resolved via SubFormat GUID first 2 bytes.
- Channels: 1..16; downmix by averaging channels per frame (float).
- `data` chunk: streamed; unknown chunks skipped with padding alignment; chunk length respected;
  truncated data → stop cleanly or `TinyAsrException.AudioDecode` if header invalid/unsupported codec.
- Output: `PcmChunk(samples: FloatArray, sourceRate: Int, channels: Int)` chunks of ~1600
  frames (100 ms); total duration computed from data size/byte rate when available.
- Non-seekable streams supported (sequential chunk walking).

### 2.3 MediaCodec decoder (`MediaCodecDecoder`)

- `MediaExtractor` selects the first track with MIME `audio/*`.
- Configures `MediaCodec` synchronously (`createDecoderByType`, `configure`, `start`).
- Loop:
  - Feed input buffers from extractor (`readSampleData`), honouring `sampleTime`; `EOS` flag at
    end.
  - Drain output buffers; on `INFO_OUTPUT_FORMAT_CHANGED` extract `KEY_SAMPLE_RATE` and
    `KEY_CHANNEL_COUNT`; handle codec output `KEY_PCM_ENCODING` (16-bit default; float output
    supported by reading FloatBuffer if reported).
  - Convert PCM16 interleaved to mono float (average channels) in blocks; emit ~1600-frame chunks.
  - Skip `BUFFER_FLAG_CODEC_CONFIG` buffers.
- Timeout handling (`10_000 µs` dequeue loops); unexpected codec error → `TinyAsrException.AudioDecode`.
- Release codec/extractor in `finally`; idempotent close.
- Progress: `output presentationTimeUs / (durationUs)` combined with native file progress.
- Formats verified on emulator: WAV/PCM, AAC in M4A, MP3, Opus in OGG, FLAC (generated with
  host ffmpeg). Support depends on device decoders; errors are typed and clear.

## 3. Resampling (`native/src/resample.rs`)

- Streaming windowed-sinc polyphase FIR:
  - `ratio = srcRate / 16000`. If `srcRate == 16000`: bit-exact passthrough.
  - Low-pass cutoff `fc = min(1.0, 16000/srcRate) * 0.9` (normalized to source Nyquist),
    Kaiser window (β≈8), half-length 16 source samples per output phase (32 taps effective,
    computed on the fly with linear interpolation of fractional positions — no large tables;
    16k/44.1k/48k/8k/32k/96k rates tested).
  - State keeps the last `2*HALF` input samples; output index tracking gives sample-accurate
    continuity across chunks; `eof=true` flushes the tail (zero-padding history) so durations
    are preserved within a few samples.
  - Amplitude preserved (sum of sinc taps normalized to 1); anti-aliasing attenuation tested
    with a 20 kHz tone at 48 kHz input (must alias-free to < -40 dB).
- Kotlin `Resampler` interface: `fun process(samples: FloatArray, eof: Boolean): FloatArray`,
  backed by native handle on the worker; `PassthroughResampler` for 16 kHz avoids JNI.
- Resampling happens per decoded chunk (~100 ms) on the native worker, not per sample in Kotlin.
  If the decoder changes `sampleRate` mid-stream (e.g. Opus output at 48 kHz), the pipeline frees and
  recreates the native resampler for the new rate. Live capture on non-16 kHz flushes the resampler
  (`eof=true`) before finishing the session.

## 4. Channel conversion and sample format

- PCM16: `short / 32768f`; 24-bit: `int24 / 8388608f`; 32-bit int: `int / 2147483648f`;
  8-bit unsigned: `(u8 - 128) / 128f`; float: clamp? no, pass through (values already [-1,1]).
- Mono downmix: average of all channels; for 5.1/7.1 layouts center-weighted would be nicer, but
  averaging is deterministic and matches general audio; documented.

## 5. Microphone capture

- `AudioCapture` interface:
  ```kotlin
  interface AudioCapture : Closeable {
      val sampleRate: Int
      fun start()
      fun read(buffer: ShortArray): Int   // blocking, runs on IO dispatcher
  }
  ```
  `MicCapture` implements it with `AudioRecord`:
  - Source: `VOICE_RECOGNITION` when `AudioSource.AUTO` or explicit; fallback `MIC` on init
    failure; `UNPROCESSED` not used (often unavailable).
  - `AudioFormat`: 16 kHz, `CHANNEL_IN_MONO`, `ENCODING_PCM_16BIT`.
  - Buffer size: `max(2 * minBufferSize, 4 * chunkSamples * 2)`.
  - Permission check before construction (`ContextCompat.checkSelfPermission(RECORD_AUDIO)`);
    library does not request permissions itself.
  - `read()` returns frames; negative/zero handled (`ERROR_DEAD_OBJECT` → error event; stop).
- Capture coroutine on `Dispatchers.IO`: reads `chunkSamples` (default 320 = 20 ms) shorts,
  converts to FloatArray, sends to bounded `Channel(capacity = 256 chunks ≈ 5.1 s)`. `send`
  suspends when full → backpressure; AudioRecord's internal buffer absorbs short jitter.
- On stop: stop capture coroutine, `AudioRecord.stop()/release()`.
- Auto LID pre-roll: the pipeline keeps a bounded 32 s `FloatBuffer`; at the speech/confidence
  milestones it runs TinyLID, and once locked it continues draining audio into a second bounded 32 s
  overflow buffer (dropping oldest samples if it fills) while the model loads. Pre-roll + overflow
  are replayed into the session in order. If model loading takes longer than the 32 s overflow
  window, the oldest buffered speech is dropped (bounded-memory policy); the capture audio channel
  holds 256 chunks (~5.1 s at 20 ms) and suspends capture when full.

## 6. Streaming pipeline timing and backpressure

```
AudioRecord 20ms chunks ──► Channel(256) ──► pipeline loop (native worker):
    - explicit language: Session.push(chunk) → events → parse → emit (Flow channel BUFFERED 64)
    - AUTO: pre-roll/LID until locked → [download/load] → Session.push(pre-roll) → push chunks
    stop() → finish() → final events → Completed
```

- Native push of 20 ms chunk takes ~1–10 ms on device (streaming pass + periodic second pass);
  the worker keeps up; if a second-pass decode takes longer (e.g. 100 ms), up to 5 s of chunks
  buffer without dropping.
- `AsrEvent` flow channel: `Channel.BUFFERED` (64) gives natural backpressure: if UI collection
  is slow, the pipeline suspends at `send`, the audio channel fills, capture suspends. Memory
  stays bounded (no unbounded queues).
- Partial events can be frequent (upstream dedups unchanged partials); parser + UI handle them.

## 7. Progress and timestamps

- File progress: decoded samples consumed / `decoded.durationSeconds` when known (otherwise 0 until
  final); reported monotonically, throttled to ≥1% change or 250 ms; final 1.0. (The pipeline keeps
  its own decoded-sample counter; native `filePosition`/`fileDuration` are not called per chunk.)
- Segment boundaries: every `Transcription.next()` piece becomes a `TranscriptionSegment`
  (words ≥1). Word start/end seconds are upstream `spans` aligned to VAD speech; `join` marks
  units written without a space.
- Live partial/commit timestamps are upstream word times (seconds from session start).

## 8. Cancellation and cleanup

- Every pipeline loop calls `coroutineContext.ensureActive()` per chunk and between native calls.
- Native handles live in a `NativeResource` holder closed in `finally` on the worker (no leaks
  on cancellation/exception).
- `AudioRecord`, `MediaCodec`, `MediaExtractor`, temp files, and channels are closed in `finally`
  blocks; `close()` is idempotent.
- Cancellation never emits `Completed`; the events flow completes exceptionally with
  `CancellationException` (or closes for `cancel()`? `ListeningSession.cancel()` cancels the job
  → flow collector receives cancellation; documented).

## 9. Test seams

- `AudioDecoder` interface (`open(source): DecodedAudio`) with `WavDecoder` and
  `MediaCodecDecoder` implementations; JVM tests use WAV files and `InputStream` temp-copy path;
  instrumentation tests cover MediaCodec formats and mic capture (emulator supports audio input;
  if unavailable, `AudioCapture` seam injects deterministic PCM for pipeline tests).
- `Resampler` tested in Rust unit tests and through host JNI.
