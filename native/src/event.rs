//! JSON serialization of tinyasr events for the JNI boundary. The schema matches the upstream C
//! API (`tinyasr.h`): arrays of typed events with fixed-decimal times and `join` only when true.

use tinyasr_engine::{Event, Word};

fn push_u64(o: &mut String, mut n: u64) {
    let mut buf = [0u8; 20];
    let mut i = 20;
    loop {
        i -= 1;
        buf[i] = b'0' + (n % 10) as u8;
        n /= 10;
        if n == 0 {
            break;
        }
    }
    for &b in &buf[i..] {
        o.push(b as char);
    }
}

fn push_fixed(o: &mut String, v: f32, dp: u32) {
    if !v.is_finite() {
        o.push_str(if dp == 3 { "0.000" } else { "0.00" });
        return;
    }
    let scale = if dp == 3 { 1000.0f64 } else { 100.0f64 };
    let n = v as f64 * scale;
    let scaled = (n.abs() + 0.5) as u64;
    if n < 0.0 && scaled > 0 {
        o.push('-');
    }
    let div = if dp == 3 { 1000 } else { 100 };
    push_u64(o, scaled / div);
    o.push('.');
    let frac = scaled % div;
    if dp == 3 {
        o.push((b'0' + (frac / 100) as u8) as char);
        o.push((b'0' + ((frac / 10) % 10) as u8) as char);
        o.push((b'0' + (frac % 10) as u8) as char);
    } else {
        o.push((b'0' + (frac / 10) as u8) as char);
        o.push((b'0' + (frac % 10) as u8) as char);
    }
}

fn esc(s: &str, o: &mut String) {
    o.push('"');
    for c in s.chars() {
        match c {
            '"' => o.push_str("\\\""),
            '\\' => o.push_str("\\\\"),
            '\n' => o.push_str("\\n"),
            c if (c as u32) < 0x20 => {
                const HEX: &[u8; 16] = b"0123456789abcdef";
                let v = c as usize;
                o.push_str("\\u00");
                o.push(HEX[(v >> 4) & 15] as char);
                o.push(HEX[v & 15] as char);
            }
            c => o.push(c),
        }
    }
    o.push('"');
}

fn words(ws: &[Word], o: &mut String) {
    o.push('[');
    for (i, w) in ws.iter().enumerate() {
        if i > 0 {
            o.push(',');
        }
        o.push_str("{\"text\":");
        esc(&w.text, o);
        o.push_str(",\"start\":");
        push_fixed(o, w.start, 2);
        o.push_str(",\"end\":");
        push_fixed(o, w.end, 2);
        o.push_str(if w.join { ",\"join\":true}" } else { "}" });
    }
    o.push(']');
}

pub fn events_json(ev: &[Event]) -> String {
    let mut o = String::from("[");
    for (i, e) in ev.iter().enumerate() {
        if i > 0 {
            o.push(',');
        }
        match e {
            Event::Commit(w) => {
                o.push_str("{\"type\":\"commit\",\"words\":");
                words(w, &mut o);
                o.push('}');
            }
            Event::Replace(w) => {
                o.push_str("{\"type\":\"replace\",\"words\":");
                words(w, &mut o);
                o.push('}');
            }
            Event::Partial { open, tail } => {
                o.push_str("{\"type\":\"partial\",\"open\":");
                words(open, &mut o);
                o.push_str(",\"tail\":");
                words(tail, &mut o);
                o.push('}');
            }
            Event::Eou { at, p } => {
                o.push_str("{\"type\":\"eou\",\"at\":");
                push_fixed(&mut o, *at, 2);
                o.push_str(",\"p\":");
                push_fixed(&mut o, *p, 3);
                o.push('}');
            }
        }
    }
    o.push(']');
    o
}

pub fn words_json(ws: &[Word]) -> String {
    let mut o = String::new();
    words(ws, &mut o);
    o
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn empty_and_commit_eou() {
        assert_eq!(events_json(&[]), "[]");
        let ev = [
            Event::Commit(vec![Word { text: "hi\t\"\\\n".into(), start: 0.0, end: 1.236, join: true }]),
            Event::Eou { at: 12.344, p: 0.9876 },
        ];
        assert_eq!(
            events_json(&ev),
            r#"[{"type":"commit","words":[{"text":"hi\u0009\"\\\n","start":0.00,"end":1.24,"join":true}]},{"type":"eou","at":12.34,"p":0.988}]"#
        );
    }

    #[test]
    fn replace_partial_and_escapes() {
        let w = |t: &str, j: bool| Word { text: t.into(), start: -0.004, end: 0.006, join: j };
        let ev = [
            Event::Replace(vec![w("سلام", false)]),
            Event::Partial { open: vec![w("a", true)], tail: vec![w("😀\n", false)] },
        ];
        let s = events_json(&ev);
        assert!(s.contains(r#"{"type":"replace","words":[{"text":"سلام","start":0.00,"end":0.01}]}"#), "{s}");
        assert!(s.contains(r#"{"type":"partial","open":[{"text":"a","start":0.00,"end":0.01,"join":true}],"tail":[{"text":"😀\n","start":0.00,"end":0.01}]}"#), "{s}");
        assert_eq!(words_json(&[]), "[]");
        assert_eq!(words_json(&[Word { text: "x".into(), start: f32::NAN, end: f32::INFINITY, join: false }]),
            r#"[{"text":"x","start":0.00,"end":0.00}]"#);
    }

    #[test]
    fn rounding_and_control_chars() {
        let ev = [Event::Eou { at: 0.006, p: 0.0005 }];
        assert_eq!(events_json(&ev), r#"[{"type":"eou","at":0.01,"p":0.001}]"#);
        let s = events_json(&[Event::Commit(vec![Word { text: "\u{1}\u{1f}".into(), start: 1.0, end: 2.0, join: false }])]);
        assert!(s.contains(r#""text":"\u0001\u001f""#), "{s}");
    }

    #[test]
    fn negative_nonzero_and_large_values() {
        let s = events_json(&[Event::Eou { at: -1.239, p: 1234.5678 }]);
        assert_eq!(s, r#"[{"type":"eou","at":-1.24,"p":1234.568}]"#);
    }
}
