//! Real-model integration tests for the Rust engine layer (used by coverage runs; skipped when
//! the test model cache is absent).
use std::path::{Path, PathBuf};

use tinyasr::engine::{format_detect, ContextHints, FileHandle, LidHandle, ModelsHandle, SessionConfig, SessionHandle};
use tinyasr::event::events_json;
use tinyasr::resample::StreamResampler;

fn cache_dir() -> PathBuf {
    std::env::var_os("TINYASR_TEST_ASSETS")
        .map(PathBuf::from)
        .unwrap_or_else(|| PathBuf::from(std::env::var("HOME").unwrap_or_default()).join(".cache/tinyasr-android"))
}

fn model(name: &str) -> Option<PathBuf> {
    let p = cache_dir().join("models").join(name);
    p.is_file().then_some(p)
}

fn read_wav_mono16(path: &Path) -> Vec<f32> {
    let b = std::fs::read(path).unwrap();
    let mut pos = 12usize;
    let mut data: &[u8] = &[];
    while pos + 8 <= b.len() {
        let id = &b[pos..pos + 4];
        let size = u32::from_le_bytes([b[pos + 4], b[pos + 5], b[pos + 6], b[pos + 7]]) as usize;
        if id == b"data" {
            data = &b[pos + 8..(pos + 8 + size).min(b.len())];
            break;
        }
        pos += 8 + size + (size & 1);
    }
    data.chunks_exact(2)
        .map(|c| i16::from_le_bytes([c[0], c[1]]) as f32 / 32768.0)
        .collect()
}

fn sample(lang: &str) -> Option<Vec<f32>> {
    let p = cache_dir().join("samples").join(lang).join(format!("{lang}_0.wav"));
    p.is_file().then(|| read_wav_mono16(&p))
}

#[test]
fn session_real_persian() {
    let (Some(fa), Some(vad), Some(para)) = (model("fa.tzf"), model("silero_vad.onnx"), model("tinypar.tpar")) else {
        eprintln!("skip: model cache missing");
        return;
    };
    let Some(pcm) = sample("fa") else { eprintln!("skip: sample missing"); return };
    let models = ModelsHandle::load(&fa, &vad, Some(&para), 2).unwrap();
    assert_eq!(models.languages(), vec!["fa".to_string()]);
    assert_eq!(models.chunk_ms(), 320);
    let bad = SessionHandle::new(models.models_ptr(), SessionConfig { lang: "xx".into(), beam: 0, low_cpu: false, hints: ContextHints::default() });
    assert!(bad.err().unwrap().contains("does not have the language"));
    let mut s = SessionHandle::new(
        models.models_ptr(),
        SessionConfig {
            lang: "fa".into(),
            beam: 1,
            low_cpu: true,
            hints: ContextHints { title: Some("تست".into()), description: Some("d".into()), caption: Some("c".into()), phrases: vec![], boost: 1.0 },
        },
    )
    .unwrap();
    assert_eq!(s.lang(), "fa");
    let mut commits = 0;
    for chunk in pcm.chunks(320) {
        let ev = s.push(chunk);
        if ev.contains("\"type\":\"commit\"") { commits += 1; }
    }
    let fin = s.finish();
    assert!(fin.starts_with('['));
    let _ = commits;
    // phrases hint path
    let mut s2 = SessionHandle::new(
        models.models_ptr(),
        SessionConfig { lang: "fa".into(), beam: 0, low_cpu: false, hints: ContextHints { title: None, description: None, caption: None, phrases: vec!["سلام".into()], boost: 1.5 } },
    )
    .unwrap();
    assert!(s2.push(&[0.0; 320]).starts_with('['));
    assert!(s2.finish().starts_with('['));
}

#[test]
fn file_real_english() {
    let (Some(en), Some(vad)) = (model("en-ru-uk.tzf"), model("silero_vad.onnx")) else {
        eprintln!("skip: model cache missing");
        return;
    };
    let Some(pcm) = sample("en") else { eprintln!("skip: sample missing"); return };
    let models = ModelsHandle::load(&en, &vad, None, 1).unwrap();
    assert_eq!(models.languages(), vec!["en", "ru", "uk"]);
    assert_eq!(models.chunk_ms(), 320);
    let mut f = FileHandle::new(
        models.models_ptr(),
        "en",
        4,
        &ContextHints { title: Some("t".into()), description: None, caption: None, phrases: vec![], boost: 0.0 },
    )
    .unwrap();
    assert_eq!(f.lang(), "en");
    let mut words = Vec::new();
    for chunk in pcm.chunks(1600) {
        f.push(chunk);
        while let Some(w) = f.next() { words.push(w); }
    }
    f.finish();
    while let Some(w) = f.next() { words.push(w); }
    let all = words.join(" ");
    assert!(all.to_lowercase().contains("communication") || all.to_lowercase().contains("channels"), "{all}");
    assert!(f.position() >= 0.0 && f.duration() > 9.0);
    // phrases hint path
    let mut f2 = FileHandle::new(models.models_ptr(), "en", 0, &ContextHints { title: None, description: None, caption: None, phrases: vec!["communication".into()], boost: 1.5 }).unwrap();
    f2.push(&pcm[..1600]);
    f2.finish();
    while f2.next().is_some() {}
}

#[test]
fn lid_real_detection() {
    let (Some(lid_path), Some(vad)) = (model("tinylid.bin"), model("silero_vad.onnx")) else {
        eprintln!("skip: model cache missing");
        return;
    };
    let Some(fa) = sample("fa") else { eprintln!("skip: sample missing"); return };
    let Some(en) = sample("en") else { eprintln!("skip: sample missing"); return };
    let lid = LidHandle::load(&lid_path, &vad, 1).unwrap();
    let langs = lid.languages();
    assert_eq!(langs.len(), 79);
    assert!(langs.contains(&"fa".to_string()));
    assert_eq!(format_detect(lid.detect(&fa)).unwrap().split('\t').next(), Some("fa"));
    let en_det = format_detect(lid.detect(&en)).unwrap();
    assert!(en_det.starts_with("en\t"), "{en_det}");
    assert!(lid.speech_seconds(&fa) > 1.0);
    assert_eq!(lid.predict(&en).len(), 79);
    assert!(lid.detect(&vec![0.0; 1600]).is_none());
    assert_eq!(lid.speech_seconds(&vec![0.0; 1600]), 0.0);
}

#[test]
fn resampler_and_event_misc() {
    let mut r = StreamResampler::new(48000).unwrap();
    let x: Vec<f32> = (0..4800).map(|i| (i as f32 * 0.05).sin() * 0.2).collect();
    let mut out = Vec::new();
    for c in x.chunks(333) { out.extend(r.process(c, false)); }
    out.extend(r.process(&[], true));
    assert!((out.len() as i64 - 1600).abs() <= 2);
    let empty: Vec<tinyasr_engine::Event> = Vec::new();
    assert_eq!(events_json(&empty), "[]");
}
