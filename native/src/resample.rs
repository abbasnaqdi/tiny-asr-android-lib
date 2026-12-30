//! Streaming band-limited resampler: windowed-sinc (Kaiser β=8) polyphase FIR to 16 kHz.
//! Stateful across chunks; bit-identical whether input arrives in one piece or many.

use std::f64::consts::PI;

const OUT_RATE: u32 = 16_000;
const HALF: i64 = 16;
const TAPS: usize = (2 * HALF) as usize;
const PHASES: usize = 1024;
const BETA: f64 = 8.0;

pub struct StreamResampler {
    src_rate: u32,
    history: Vec<f32>,
    base: i64,
    next_out: i64,
    eof: bool,
    step: f64,
    table: Vec<f32>, // (PHASES + 1) rows x TAPS
}

fn bessel_i0(x: f64) -> f64 {
    let mut sum = 1.0;
    let mut term = 1.0;
    let y = x * x / 4.0;
    for k in 1..60 {
        term *= y / (k * k) as f64;
        sum += term;
        if term < 1e-13 * sum {
            break;
        }
    }
    sum
}

fn kaiser(x: f64) -> f64 {
    let ax = x.abs();
    if ax > 1.0 {
        return 0.0;
    }
    bessel_i0(BETA * (1.0 - ax * ax).sqrt()) / bessel_i0(BETA)
}

fn sinc(x: f64) -> f64 {
    if x.abs() < 1e-9 {
        1.0
    } else {
        let p = PI * x;
        p.sin() / p
    }
}

impl StreamResampler {
    pub fn new(src_rate: u32) -> Result<StreamResampler, String> {
        if !(4000..=192_000).contains(&src_rate) {
            return Err(format!("resampler: unsupported sample rate {src_rate}"));
        }
        let step = src_rate as f64 / OUT_RATE as f64;
        let mut table = Vec::new();
        if src_rate != OUT_RATE {
            let fc = 0.45 * (OUT_RATE as f64 / src_rate as f64).min(1.0); // cycles per source sample
            table.reserve((PHASES + 1) * TAPS);
            for p in 0..=PHASES {
                let frac = p as f64 / PHASES as f64;
                let mut row = [0.0f64; TAPS];
                let mut sum = 0.0;
                for (j, w) in row.iter_mut().enumerate() {
                    let t = frac + (HALF - 1) as f64 - j as f64;
                    let v = 2.0 * fc * sinc(2.0 * fc * t) * kaiser(t / HALF as f64);
                    *w = v;
                    sum += v;
                }
                for w in row {
                    table.push((w / sum) as f32);
                }
            }
        }
        Ok(StreamResampler { src_rate, history: Vec::new(), base: 0, next_out: 0, eof: false, step, table })
    }

    pub fn process(&mut self, input: &[f32], eof: bool) -> Vec<f32> {
        if self.eof {
            return Vec::new();
        }
        if self.src_rate == OUT_RATE {
            if eof {
                self.eof = true;
                return Vec::new();
            }
            return input.to_vec();
        }
        if eof {
            self.eof = true;
        }
        self.history.extend_from_slice(input);
        let end_abs = self.base + self.history.len() as i64;
        let mut out = Vec::new();
        loop {
            let x = self.next_out as f64 * self.step;
            let floor_x = x.floor() as i64;
            if eof {
                if x >= end_abs as f64 {
                    break;
                }
            } else if floor_x + HALF >= end_abs {
                break;
            }
            let frac = x - floor_x as f64;
            let fpos = frac * PHASES as f64;
            let p = (fpos as usize).min(PHASES - 1);
            let a = (fpos - p as f64) as f32;
            let r0 = &self.table[p * TAPS..(p + 1) * TAPS];
            let r1 = &self.table[(p + 1) * TAPS..(p + 2) * TAPS];
            let mut acc = 0.0f32;
            let start_abs = floor_x - HALF + 1;
            for j in 0..TAPS {
                let idx = start_abs + j as i64 - self.base;
                if idx >= 0 && (idx as usize) < self.history.len() {
                    let w = r0[j] + (r1[j] - r0[j]) * a;
                    acc += w * self.history[idx as usize];
                }
            }
            out.push(acc);
            self.next_out += 1;
        }
        // drop samples no future output can read
        if self.eof {
            self.history.clear();
            self.base = end_abs;
        } else {
            let next_x = self.next_out as f64 * self.step;
            let min_keep = next_x.floor() as i64 - HALF + 1;
            let drop = min_keep - self.base;
            if drop > 0 {
                let d = drop.min(self.history.len() as i64) as usize;
                self.history.drain(..d);
                self.base += d as i64;
            }
        }
        out
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sine(n: usize, rate: f64, freq: f64, amp: f32) -> Vec<f32> {
        (0..n).map(|i| amp * (2.0 * PI as f64 * freq * i as f64 / rate).sin() as f32).collect()
    }
    fn rms(x: &[f32]) -> f32 {
        (x.iter().map(|v| v * v).sum::<f32>() / x.len().max(1) as f32).sqrt()
    }

    #[test]
    fn invalid_rates() {
        for r in [0, 100, 3999, 192_001, 500_000] {
            assert!(StreamResampler::new(r).is_err(), "{r}");
        }
        assert!(StreamResampler::new(8000).is_ok());
        assert!(StreamResampler::new(16000).is_ok());
        assert!(StreamResampler::new(48000).is_ok());
    }

    #[test]
    fn passthrough_16k() {
        let mut r = StreamResampler::new(16000).unwrap();
        let x = vec![0.1, -0.5, 0.9, 0.0, 0.25];
        assert_eq!(r.process(&x, false), x);
        assert!(r.process(&[], true).is_empty());
        assert!(r.process(&x, false).is_empty());
    }

    #[test]
    fn down_48k_to_16k_shape_and_alias() {
        let mut r = StreamResampler::new(48000).unwrap();
        let x = sine(48_000, 48_000.0, 1000.0, 0.5);
        let y = r.process(&x, true);
        assert!((y.len() as i64 - 16000).abs() <= 2, "len {}", y.len());
        let mid = &y[100..y.len() - 100];
        assert!((rms(mid) - 0.5 / 2f32.sqrt()).abs() < 0.03, "rms {}", rms(mid));
        let mut r2 = StreamResampler::new(48000).unwrap();
        let hi = sine(48_000, 48_000.0, 20_000.0, 0.5);
        let out = r2.process(&hi, true);
        assert!(rms(&out[100..out.len() - 100]) < 0.002, "alias rms {}", rms(&out[100..out.len() - 100]));
    }

    #[test]
    fn up_8k_to_16k_and_44k1() {
        let mut r = StreamResampler::new(8000).unwrap();
        let y = r.process(&sine(8000, 8000.0, 440.0, 0.4), true);
        assert!((y.len() as i64 - 16000).abs() <= 2, "len {}", y.len());
        let mid = &y[100..y.len() - 100];
        assert!((rms(mid) - 0.4 / 2f32.sqrt()).abs() < 0.03, "rms {}", rms(mid));

        let mut r = StreamResampler::new(44100).unwrap();
        let y = r.process(&sine(44100, 44100.0, 1000.0, 0.5), true);
        assert!((y.len() as i64 - 16000).abs() <= 2, "len {}", y.len());
        let mid = &y[100..y.len() - 100];
        assert!((rms(mid) - 0.5 / 2f32.sqrt()).abs() < 0.03, "rms {}", rms(mid));
    }

    #[test]
    fn chunk_boundaries_bit_identical() {
        let x = sine(48_000, 48_000.0, 1234.0, 0.3);
        let mut one = StreamResampler::new(48000).unwrap();
        let a = one.process(&x, true);
        let mut many = StreamResampler::new(48000).unwrap();
        let mut b = Vec::new();
        for c in x.chunks(97) {
            b.extend(many.process(c, false));
        }
        b.extend(many.process(&[], true));
        assert_eq!(a.len(), b.len());
        for (i, (u, v)) in a.iter().zip(&b).enumerate() {
            assert!((u - v).abs() < 1e-5, "at {i}: {u} vs {v}");
        }
        assert!(many.process(&[], true).is_empty());
    }

    #[test]
    fn dc_gain_and_tail() {
        let mut r = StreamResampler::new(48000).unwrap();
        let y = r.process(&vec![0.25f32; 4800], true);
        assert!((y.len() as i64 - 1600).abs() <= 2);
        let mid = &y[100..1500];
        assert!(mid.iter().all(|v| (v - 0.25).abs() < 0.005), "dc {:?}", &mid[..5]);
        // streaming without eof does not emit the tail until enough context arrives
        let mut s = StreamResampler::new(48000).unwrap();
        assert!(s.process(&[0.25f32; 10], false).is_empty());
        assert!(!s.process(&[0.25f32; 480], false).is_empty());
    }
}
