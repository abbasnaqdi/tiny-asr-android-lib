//! Typed layer around the vendored TinyTranslate engine. Pure Rust and independently unit-testable;
//! the JNI module only marshals arguments and catches panics.

use std::path::Path;
use std::sync::Arc;

use tinytranslate_engine::{SharedCore, TranslateOptions, Translator};

pub struct TranslateHandle {
    translator: Translator,
}

impl TranslateHandle {
    /// Loads a directed translator (`src -> tgt`) from uncompressed `.ttpack` files.
    pub fn load(
        core_path: &Path,
        source_path: &Path,
        source_input_path: &Path,
        target_path: &Path,
        target_output_path: &Path,
        threads: usize,
    ) -> Result<Box<Self>, String> {
        for (label, path) in [
            ("core", core_path),
            ("source", source_path),
            ("source_input", source_input_path),
            ("target", target_path),
            ("target_output", target_output_path),
        ] {
            if !path.is_file() {
                return Err(format!("translate {} file missing: {}", label, path.display()));
            }
        }
        let core = SharedCore::from_file(core_path).map_err(|e| format!("translate core: {e}"))?;
        let mut translator = Translator::load_with_core(
            Arc::new(core),
            source_path,
            source_input_path,
            target_path,
            target_output_path,
        )
        .map_err(|e| format!("translate model: {e}"))?;
        let threads = normalize_threads(threads);
        if threads > 1 {
            translator.set_threads(threads);
        }
        Ok(Box::new(Self { translator }))
    }

    pub fn translate(
        &self,
        text: &str,
        beam: u32,
        is_html: bool,
        ctrl_mask: u32,
        length_penalty: f32,
        max_tokens_per_chunk: u32,
    ) -> String {
        let opt = TranslateOptions {
            is_html,
            beam: normalize_beam(beam),
            length_penalty: normalize_length_penalty(length_penalty),
            max_tokens_per_chunk: (max_tokens_per_chunk as usize).min(4096),
            ctrl_mask: (ctrl_mask & 0x3ff) as u16,
        };
        self.translator.translate_with_options(text, opt)
    }

    pub fn source_language(&self) -> &str {
        self.translator.src_lang()
    }

    pub fn target_language(&self) -> &str {
        self.translator.tgt_lang()
    }
}

fn normalize_beam(beam: u32) -> usize {
    if beam == 0 {
        tinytranslate_engine::DEFAULT_BEAM
    } else {
        beam.clamp(1, 8) as usize
    }
}

fn normalize_length_penalty(value: f32) -> f32 {
    if value.is_finite() && value > 0.0 {
        value
    } else {
        tinytranslate_engine::DEFAULT_LENGTH_PENALTY
    }
}

fn normalize_threads(threads: usize) -> usize {
    threads.clamp(1, 16)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn beam_defaults_and_clamps() {
        assert_eq!(normalize_beam(0), 4);
        assert_eq!(normalize_beam(1), 1);
        assert_eq!(normalize_beam(4), 4);
        assert_eq!(normalize_beam(8), 8);
        assert_eq!(normalize_beam(99), 8);
    }

    #[test]
    fn length_penalty_falls_back_for_invalid_values() {
        assert_eq!(normalize_length_penalty(0.6), 0.6);
        assert_eq!(normalize_length_penalty(0.0), 0.6);
        assert_eq!(normalize_length_penalty(-1.0), 0.6);
        assert_eq!(normalize_length_penalty(f32::NAN), 0.6);
        assert_eq!(normalize_length_penalty(f32::INFINITY), 0.6);
    }

    #[test]
    fn threads_clamp() {
        assert_eq!(normalize_threads(0), 1);
        assert_eq!(normalize_threads(4), 4);
        assert_eq!(normalize_threads(64), 16);
    }

    #[test]
    fn load_reports_missing_files() {
        let p = Path::new("/nonexistent/core.ttpack");
        let err = match TranslateHandle::load(p, p, p, p, p, 1) {
            Ok(_) => panic!("expected missing file error"),
            Err(e) => e,
        };
        assert!(err.contains("core file missing"), "{err}");
    }

    #[test]
    fn load_reports_missing_source_input_file() {
        let dir = std::env::temp_dir();
        let core = dir.join("tinytranslate-test-missing-core.ttpack");
        let src = dir.join("tinytranslate-test-missing-src.ttpack");
        std::fs::write(&core, b"not a pack").unwrap();
        std::fs::write(&src, b"not a pack").unwrap();
        let missing = dir.join("tinytranslate-test-missing-src-in.ttpack");
        let _ = std::fs::remove_file(&missing);
        let err = match TranslateHandle::load(&core, &src, &missing, &src, &src, 1) {
            Ok(_) => panic!("expected missing source_input"),
            Err(e) => e,
        };
        let _ = std::fs::remove_file(&core);
        let _ = std::fs::remove_file(&src);
        assert!(err.contains("source_input file missing"), "{err}");
    }

    #[test]
    fn load_reports_invalid_core_format() {
        let dir = std::env::temp_dir();
        let core = dir.join("tinytranslate-test-bad-core.ttpack");
        let src = dir.join("tinytranslate-test-bad-src.ttpack");
        for p in [&core, &src] {
            std::fs::write(p, b"TTPACK03-invalid").unwrap();
        }
        let err = match TranslateHandle::load(&core, &src, &src, &src, &src, 1) {
            Ok(_) => panic!("expected invalid core error"),
            Err(e) => e,
        };
        for p in [&core, &src] {
            let _ = std::fs::remove_file(p);
        }
        assert!(err.contains("translate core"), "{err}");
    }
}
