//! Typed handle layer around the upstream engine. All functions here are pure Rust and unit
//! testable; the JNI module only marshals arguments and catches panics.

use std::path::Path;
use std::time::Instant;

use tinyasr_engine::lid::{Mode, Model as LidModel};
use tinyasr_engine::{Event, Models, Options, Session, Transcription};

use crate::event::{events_json, words_json};

pub struct ModelsHandle {
    models: Models,
}

impl ModelsHandle {
    pub fn load(asr: &Path, vad: &Path, para: Option<&Path>, threads: usize) -> Result<Box<ModelsHandle>, String> {
        let mut models = Models::load_file(asr, vad).map_err(|e| e.to_string())?;
        if let Some(p) = para {
            models.set_para_file(Some(p)).map_err(|e| format!("para: {e}"))?;
        }
        if threads > 1 {
            models.set_threads(threads);
        }
        Ok(Box::new(ModelsHandle { models }))
    }

    pub fn languages(&self) -> Vec<String> {
        self.models.langs().into_iter().map(str::to_string).collect()
    }

    pub fn chunk_ms(&self) -> u32 {
        self.models.chunk_ms()
    }

    /// Raw pointer to the inner `Models`. Stable while the boxed handle lives; Kotlin guarantees
    /// the models handle outlives every session/file created from it.
    pub fn models_ptr(&self) -> *const Models {
        &self.models
    }
}

pub struct ContextHints {
    pub title: Option<String>,
    pub description: Option<String>,
    pub caption: Option<String>,
    pub phrases: Vec<String>,
    pub boost: f32,
}

impl Default for ContextHints {
    fn default() -> Self {
        ContextHints { title: None, description: None, caption: None, phrases: Vec::new(), boost: 0.0 }
    }
}

pub struct SessionConfig {
    pub lang: String,
    pub beam: u32,
    pub low_cpu: bool,
    pub hints: ContextHints,
}

pub struct SessionHandle {
    session: Session<'static>,
}

impl SessionHandle {
    pub fn new(models: *const Models, cfg: SessionConfig) -> Result<Box<SessionHandle>, String> {
        if models.is_null() {
            return Err("null models handle".into());
        }
        let m: &'static Models = unsafe { &*models };
        let mut opt = Options::default();
        let start = Instant::now();
        opt.clock = Some(Box::new(move || start.elapsed().as_secs_f64()));
        if cfg.beam > 0 {
            opt.beam = cfg.beam as usize;
        }
        opt.low_cpu = cfg.low_cpu;
        let mut s = Session::new(m, &cfg.lang, opt)?;
        let h = &cfg.hints;
        if !h.phrases.is_empty() {
            let refs: Vec<&str> = h.phrases.iter().map(String::as_str).collect();
            s.set_context_phrases(&refs, h.boost);
        } else if h.title.is_some() || h.description.is_some() || h.caption.is_some() {
            let t = h.title.as_deref().unwrap_or("");
            let c = h.caption.as_deref().unwrap_or("");
            let d = h.description.as_deref().unwrap_or("");
            s.set_context(&[(t, 2.0), (c, 1.3), (d, 1.0)], h.boost);
        }
        Ok(Box::new(SessionHandle { session: s }))
    }

    pub fn push(&mut self, pcm: &[f32]) -> String {
        events_json(&self.session.push(pcm))
    }

    pub fn finish(&mut self) -> String {
        events_json(&self.session.finish())
    }

    pub fn lang(&self) -> String {
        self.session.lang().to_string()
    }
}

pub struct FileHandle {
    file: Transcription<'static>,
}

impl FileHandle {
    pub fn new(models: *const Models, lang: &str, beam: u32, hints: &ContextHints) -> Result<Box<FileHandle>, String> {
        if models.is_null() {
            return Err("null models handle".into());
        }
        let m: &'static Models = unsafe { &*models };
        let beam = if beam == 0 { tinyasr_engine::DEFAULT_BEAM } else { beam as usize };
        let mut f = Transcription::new(m, lang, beam)?;
        if !hints.phrases.is_empty() {
            let refs: Vec<&str> = hints.phrases.iter().map(String::as_str).collect();
            f.set_context_phrases(&refs, hints.boost);
        } else if hints.title.is_some() || hints.description.is_some() || hints.caption.is_some() {
            let t = hints.title.as_deref().unwrap_or("");
            let c = hints.caption.as_deref().unwrap_or("");
            let d = hints.description.as_deref().unwrap_or("");
            f.set_context(&[(t, 2.0), (c, 1.3), (d, 1.0)], hints.boost);
        }
        Ok(Box::new(FileHandle { file: f }))
    }

    pub fn push(&mut self, pcm: &[f32]) {
        self.file.push(pcm);
    }

    pub fn finish(&mut self) {
        self.file.finish();
    }

    pub fn next(&mut self) -> Option<String> {
        self.file.next().map(|ws| words_json(&ws))
    }

    pub fn position(&self) -> f32 {
        self.file.position()
    }

    pub fn duration(&self) -> f32 {
        self.file.duration()
    }

    pub fn lang(&self) -> String {
        self.file.lang().to_string()
    }
}

pub struct LidHandle {
    model: LidModel,
}

impl LidHandle {
    pub fn load(path: &Path, vad: &Path, threads: usize) -> Result<Box<LidHandle>, String> {
        let mut model = LidModel::from_file(path).map_err(|e| e.to_string())?;
        let vad_bytes = std::fs::read(vad).map_err(|_| "vad file: cannot read".to_string())?;
        model.set_vad(&vad_bytes).map_err(|e| e.to_string())?;
        model.set_threads(threads.max(1));
        Ok(Box::new(LidHandle { model }))
    }

    pub fn languages(&self) -> Vec<String> {
        self.model.languages().to_vec()
    }

    pub fn detect(&self, pcm: &[f32]) -> Option<(String, f32)> {
        self.model.detect(pcm, &[])
    }

    pub fn speech_seconds(&self, pcm: &[f32]) -> f64 {
        self.model
            .speech_ranges(pcm)
            .map(|r| r.iter().map(|&(s, e)| (e - s) as f64).sum::<f64>() / 16_000.0)
            .unwrap_or(0.0)
    }

    pub fn predict(&self, pcm: &[f32]) -> Vec<f32> {
        self.model.predict_parallel(pcm, Mode::Fast)
    }
}

pub fn format_detect(d: Option<(String, f32)>) -> Option<String> {
    d.map(|(lang, p)| format!("{lang}\t{p:.4}"))
}

pub fn event_count(ev: &[Event]) -> usize {
    ev.len()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detect_formatting() {
        assert_eq!(format_detect(None), None);
        assert_eq!(format_detect(Some(("fa".into(), 0.91234))), Some("fa\t0.9123".into()));
    }

    #[test]
    fn load_errors_are_strings() {
        let bad = Path::new("/nonexistent/tinyasr/none.tzf");
        assert!(ModelsHandle::load(bad, bad, None, 1).is_err());
        assert!(LidHandle::load(bad, bad, 1).is_err());
        let dir = std::env::temp_dir().join("tinyasr-jni-test-corrupt");
        std::fs::create_dir_all(&dir).unwrap();
        let asr = dir.join("asr.tzf");
        let vad = dir.join("vad.onnx");
        std::fs::write(&asr, b"NOTTZF7").unwrap();
        std::fs::write(&vad, b"not onnx").unwrap();
        let e = ModelsHandle::load(&asr, &vad, None, 1).err().unwrap();
        assert!(e.contains("not a tinyasr model file"), "{e}");
        assert!(LidHandle::load(&asr, &vad, 1).is_err());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn null_and_invalid_sessions() {
        let m = std::ptr::null();
        let cfg = SessionConfig { lang: "en".into(), beam: 0, low_cpu: false, hints: ContextHints::default() };
        assert!(SessionHandle::new(m, cfg).is_err());
        assert!(FileHandle::new(m, "en", 0, &ContextHints::default()).is_err());
    }
}
