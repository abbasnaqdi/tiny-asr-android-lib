#!/usr/bin/env python3
"""Build or verify the TinyASR Android model catalog from the upstream model files.

Usage:
  tools/build_catalog.py --upstream /path/to/tinyasr --write catalog/tinyasr-catalog.json
  tools/build_catalog.py --upstream /path/to/tinyasr --check catalog/tinyasr-catalog.json
  tools/build_catalog.py --check-upstream catalog/tinyasr-catalog.json   (queries Hugging Face)

The catalog is derived from the actual runtime model files (TZF headers, tinypar/tinylid/VAD
payloads), never from file names alone.
"""
import argparse, gzip, hashlib, json, os, struct, sys, urllib.request

HF_REPO = "TelegramMessenger/TinyASR"
UPSTREAM_REPO = "https://github.com/dkaraush/tinyasr"
UPSTREAM_REV = "c2e03f26442ab2e4b9e14c3919a85eede2f86d84"
HF_REV = "0b8ad96c026b90e3d47e20fa2b3d7b0c87a68239"
HF_URL = f"https://huggingface.co/{HF_REPO}/resolve/{HF_REV}/models/"

# --------------------------------------------------------------------------- language metadata

# English display names for base ISO 639-1/3 codes present in the ASR models.
EN = {
    "af": "Afrikaans", "am": "Amharic", "ar": "Arabic", "as": "Assamese", "az": "Azerbaijani",
    "ba": "Bashkir", "be": "Belarusian", "bg": "Bulgarian", "bn": "Bengali", "bs": "Bosnian",
    "cs": "Czech", "da": "Danish", "de": "German", "el": "Greek", "en": "English", "es": "Spanish",
    "et": "Estonian", "fa": "Persian", "fi": "Finnish", "fr": "French", "gu": "Gujarati",
    "he": "Hebrew", "hi": "Hindi", "hr": "Croatian", "hu": "Hungarian", "hy": "Armenian",
    "id": "Indonesian", "is": "Icelandic", "it": "Italian", "ja": "Japanese", "ka": "Georgian",
    "kk": "Kazakh", "km": "Khmer", "kn": "Kannada", "ko": "Korean", "ku": "Kurdish",
    "ky": "Kyrgyz", "lo": "Lao", "lt": "Lithuanian", "lv": "Latvian", "mk": "Macedonian",
    "ml": "Malayalam", "mn": "Mongolian", "mr": "Marathi", "ms": "Malay", "my": "Burmese",
    "nl": "Dutch", "no": "Norwegian", "or": "Odia", "pa": "Punjabi", "pl": "Polish",
    "pt": "Portuguese", "ro": "Romanian", "ru": "Russian", "si": "Sinhala", "sk": "Slovak",
    "sl": "Slovenian", "sq": "Albanian", "sr": "Serbian", "sv": "Swedish", "ta": "Tamil",
    "te": "Telugu", "tg": "Tajik", "th": "Thai", "tk": "Turkmen", "tr": "Turkish", "tt": "Tatar",
    "uk": "Ukrainian", "ur": "Urdu", "uz": "Uzbek", "vi": "Vietnamese", "yue": "Cantonese",
    "zh": "Chinese",
}

# Native names (endonyms) for base languages and variants.
NATIVE = {
    "af": "Afrikaans", "am": "አማርኛ", "ar": "العربية", "as": "অসমীয়া", "az": "Azərbaycan dili",
    "ba": "Башҡортса", "be": "Беларуская", "bg": "Български", "bn": "বাংলা", "bs": "Bosanski",
    "cs": "Čeština", "da": "Dansk", "de": "Deutsch", "el": "Ελληνικά", "en": "English",
    "es": "Español", "et": "Eesti", "fa": "فارسی", "fi": "Suomi", "fr": "Français",
    "gu": "ગુજરાતી", "he": "עברית", "hi": "हिन्दी", "hr": "Hrvatski", "hu": "Magyar",
    "hy": "Հայերեն", "id": "Bahasa Indonesia", "is": "Íslenska", "it": "Italiano",
    "ja": "日本語", "ka": "ქართული", "kk": "Қазақша", "km": "ខ្មែរ", "kn": "ಕನ್ನಡ",
    "ko": "한국어", "ku": "Kurdî", "ky": "Кыргызча", "lo": "ລາວ", "lt": "Lietuvių",
    "lv": "Latviešu", "mk": "Македонски", "ml": "മലയാളം", "mn": "Монгол", "mr": "मराठी",
    "ms": "Bahasa Melayu", "my": "မြန်မာ", "nl": "Nederlands", "no": "Norsk", "or": "ଓଡ଼ିଆ",
    "pa": "ਪੰਜਾਬੀ", "pl": "Polski", "pt": "Português", "ro": "Română", "ru": "Русский",
    "si": "සිංහල", "sk": "Slovenčina", "sl": "Slovenščina", "sq": "Shqip", "sr": "Српски",
    "sv": "Svenska", "ta": "தமிழ்", "te": "తెలుగు", "tg": "Тоҷикӣ", "th": "ไทย",
    "tk": "Türkmençe", "tr": "Türkçe", "tt": "Татарча", "uk": "Українська", "ur": "اردو",
    "uz": "Oʻzbekcha", "vi": "Tiếng Việt", "yue": "廣東話", "zh": "中文",
}

# display/native overrides for variant codes; key = upstream code.
VARIANTS = {
    "ar-EG": ("Arabic (Egyptian)", "العربية (مصر)"),
    "ar-Levantine": ("Arabic (Levantine)", "العربية (الشام)"),
    "ar-Gulf": ("Arabic (Gulf)", "العربية (الخليج)"),
    "ar-IQ": ("Arabic (Iraqi)", "العربية (العراق)"),
    "ar-MA": ("Arabic (Moroccan)", "العربية (المغرب)"),
    "ar-DZ": ("Arabic (Algerian)", "العربية (الجزائر)"),
    "ar-TN": ("Arabic (Tunisian)", "العربية (تونس)"),
    "ar-LY": ("Arabic (Libyan)", "العربية (ليبيا)"),
    "ar-SD": ("Arabic (Sudanese)", "العربية (السودان)"),
    "ar-YE": ("Arabic (Yemeni)", "العربية (اليمن)"),
    "ar-MR": ("Arabic (Mauritanian)", "العربية (موريتانيا)"),
    "no-Bokmål": ("Norwegian (Bokmål)", "Norsk (bokmål)"),
    "no-Nynorsk": ("Norwegian (Nynorsk)", "Norsk (nynorsk)"),
    "sr_latn": ("Serbian (Latin)", "Srpski (latinica)"),
    "uz-Latn": ("Uzbek (Latin)", "Oʻzbekcha (lotin)"),
    "uz-Cyrl": ("Uzbek (Cyrillic)", "Ўзбекча (кирилл)"),
    "uz-Latin-Russian": ("Uzbek (Mixed Latin–Russian)", "Oʻzbekcha (aralash)"),
    "hi-Deva": ("Hindi (Devanagari only)", "हिन्दी (केवल देवनागरी)"),
    "mr-Deva": ("Marathi (Devanagari only)", "मराठी (केवल देवनागरी)"),
    "ja-Hira": ("Japanese (Hiragana)", "日本語 (ひらがな)"),
    "ja-Kana": ("Japanese (Katakana)", "日本語 (カタカナ)"),
    "zh-Hans": ("Chinese (Simplified)", "中文 (简体)"),
    "zh-Hant": ("Chinese (Traditional)", "中文 (繁體)"),
    "ku-Kurmanji": ("Kurdish (Kurmanji)", "Kurdî (Kurmancî)"),
    "ku-Sorani": ("Kurdish (Sorani)", "کوردی (سۆرانی)"),
}

# Required BCP-47 script subtag where the upstream code does not carry one.
SCRIPT = {
    "af": "Latn", "am": "Ethi", "ar": "Arab", "as": "Beng", "az": "Latn", "ba": "Cyrl",
    "be": "Cyrl", "bg": "Cyrl", "bn": "Beng", "bs": "Latn", "cs": "Latn", "da": "Latn",
    "de": "Latn", "el": "Grek", "en": "Latn", "es": "Latn", "et": "Latn", "fa": "Arab",
    "fi": "Latn", "fr": "Latn", "gu": "Gujr", "he": "Hebr", "hi": "Deva", "hr": "Latn",
    "hu": "Latn", "hy": "Armn", "id": "Latn", "is": "Latn", "it": "Latn", "ja": "Jpan",
    "ka": "Geor", "kk": "Cyrl", "km": "Khmr", "kn": "Knda", "ko": "Hang", "ku": "Latn",
    "ky": "Cyrl", "lo": "Laoo", "lt": "Latn", "lv": "Latn", "mk": "Cyrl", "ml": "Mlym",
    "mn": "Cyrl", "mr": "Deva", "ms": "Latn", "my": "Mymr", "nl": "Latn", "no": "Latn",
    "or": "Orya", "pa": "Guru", "pl": "Latn", "pt": "Latn", "ro": "Latn", "ru": "Cyrl",
    "si": "Sinh", "sk": "Latn", "sl": "Latn", "sq": "Latn", "sr": "Cyrl", "sv": "Latn",
    "ta": "Taml", "te": "Telu", "tg": "Cyrl", "th": "Thai", "tk": "Latn", "tr": "Latn",
    "tt": "Cyrl", "uk": "Cyrl", "ur": "Arab", "uz": "Latn", "vi": "Latn", "yue": "Hant",
    "zh": "Hans",
}
SCRIPT_VARIANT = {
    "sr_latn": "Latn", "uz-Latn": "Latn", "uz-Cyrl": "Cyrl", "uz-Latin-Russian": "Latn",
    "hi-Deva": "Deva", "mr-Deva": "Deva", "ja-Hira": "Hira", "ja-Kana": "Kana",
    "zh-Hans": "Hans", "zh-Hant": "Hant", "ku-Kurmanji": "Latn", "ku-Sorani": "Arab",
}
BCP47 = {
    "sr_latn": "sr-Latn",
    "no-Bokmål": "nb",
    "no-Nynorsk": "nn",
    "ku-Kurmanji": "kmr",
    "ku-Sorani": "ckb",
    "uz-Latin-Russian": "uz-Latn-x-mixed",
}
# Packs that share a language code: which pack is the canonical default for the base code.
# `en` follows the published English benchmark pack (en-ru-uk); `fa` and `bn` use their dedicated packs.
DEFAULT_PACK = {"en": "en-ru-uk", "fa": "fa", "bn": "bn"}
# LID (tinylid) code -> ASR variant code, where they differ. Names the model file may not use directly.
LID_MAP = {
    "ckb": "ku-Sorani", "kmr": "ku-Kurmanji", "no": "no-Bokmål", "zh": "zh-Hans",
    "uz": "uz-Latn", "sr": "sr", "hi": "hi", "mr": "mr", "ja": "ja",
}

# --------------------------------------------------------------------------- upstream parsing


def _read(b, p, fmt):
    s = struct.calcsize(fmt)
    return struct.unpack_from(fmt, b, p), p + s


def parse_tzf(raw):
    p = 4
    magic = raw[:4].decode()
    (ncfg,), p = _read(raw, p, "<I")
    cfg = {}
    for _ in range(ncfg):
        (ln,), p = _read(raw, p, "<H")
        k = raw[p:p + ln].decode(); p += ln
        (v,), p = _read(raw, p, "<i"); cfg[k] = v
    text = {}
    if magic != "TZF1" and magic != "TZF2":
        (nt,), p = _read(raw, p, "<I")
        for _ in range(nt):
            (ln,), p = _read(raw, p, "<H")
            k = raw[p:p + ln].decode(); p += ln
            (ln,), p = _read(raw, p, "<H")
            text[k] = raw[p:p + ln].decode(); p += ln
    (ntensors,), p = _read(raw, p, "<I")
    v2 = magic != "TZF1"
    for _ in range(ntensors):
        (ln,), p = _read(raw, p, "<H")
        p += ln
        integer = raw[p] if v2 else 0
        if v2:
            p += 1
        nd = raw[p]; p += 1
        dims = []
        for _ in range(nd):
            (d,), p = _read(raw, p, "<I"); dims.append(d)
        n = 1
        for d in dims:
            n *= d
        if not integer:
            p = (p + 3) & ~3
            p += n * 4
        else:
            bits = raw[p]; p += 1
            (group,), p = _read(raw, p, "<I")
            st = raw[p]; p += 1
            p = (p + 3) & ~3
            rows = dims[0]
            row = (n // rows + group - 1) // group * group
            total = rows * row
            p += (total + 1) // 2 if bits == 4 else total
            p = (p + 3) & ~3
            p += total // group * (2 if st == 1 else 4)
    (npieces,), p = _read(raw, p, "<I")
    for _ in range(npieces):
        (ln,), p = _read(raw, p, "<H"); p += ln
    if p != len(raw):
        raise ValueError(f"TZF parse ended at {p}/{len(raw)} bytes")
    return magic, cfg, text


def parse_tinylid(raw):
    if raw[:4] != b"TLID":
        raise ValueError("not a tinylid file")
    ver, n_mels, d, heads, n_layers, n_langs = struct.unpack_from("<6I", raw, 4)
    p = 4 + 24 + 4 * n_layers
    langs = []
    for _ in range(n_langs):
        ln = raw[p]; p += 1
        raw_lang = raw[p:p + ln].decode("utf-8"); p += ln
        code = raw_lang.split("\x00")[0]
        langs.append(code)
    return {"ver": ver, "nMels": n_mels, "dModel": d, "heads": heads, "layers": n_layers,
            "languages": langs}


def hf_paths_info(paths):
    body = json.dumps({"paths": ["models/" + p for p in paths]}).encode()
    req = urllib.request.Request(
        f"https://huggingface.co/api/models/{HF_REPO}/paths-info/{HF_REV}",
        data=body, headers={"Content-Type": "application/json", "User-Agent": "tinyasr-android-catalog"},
    )
    info = {x["path"].split("/", 1)[1]: x for x in json.load(urllib.request.urlopen(req, timeout=60))}
    return info


def blob(path, hf=None):
    gz = open(path, "rb").read()
    raw = gzip.decompress(gz)
    name = os.path.basename(path)
    meta = (hf or {}).get(name)
    return {
        "gzSize": meta["size"] if meta else len(gz),
        "rawSize": len(raw),
        "sha256Gz": meta["lfs"]["oid"] if meta else hashlib.sha256(gz).hexdigest(),
        "sha256Raw": hashlib.sha256(raw).hexdigest(),
    }


def build(upstream, use_hf=True):
    models = os.path.join(upstream, "models")
    files = sorted(f for f in os.listdir(models) if f.endswith(".tzf.gz"))
    hf = hf_paths_info(files + ["silero_vad.onnx.gz", "tinylid.bin.gz", "tinypar.tpar.gz"]) if use_hf else {}
    packs = []
    languages = []
    for fname in files:
        path = os.path.join(models, fname)
        gz = open(path, "rb").read()
        raw = gzip.decompress(gz)
        magic, cfg, text = parse_tzf(raw)
        stem = fname[:-len(".tzf.gz")]
        n = cfg["n_langs"]
        codes = [text[f"lang.{k}"] for k in range(n)]
        arch = "zapformer" if cfg.get("arch") == 1 else "zipformer"
        rules = {}
        for k, code in enumerate(codes):
            r = {}
            prefix = f"lang.{k}."
            for key, val in text.items():
                if key.startswith(prefix):
                    r[key[len(prefix):]] = val
            if cfg.get(f"lang.{k}.syllables"):
                r["units"] = "khmer"
            rules[code] = r
        hf_meta = hf.get(fname)
        if use_hf and (hf_meta is None or (hf_meta.get("lfs") or {}).get("oid") is None):
            raise ValueError(f"{fname}: no pinned HF LFS metadata")
        vad_on = float(text["vad_on"]) if "vad_on" in text else 0.5
        vad_off = float(text["vad_off"]) if "vad_off" in text else (vad_on * 0.7 if "vad_on" in text else 0.35)
        pack = {
            "id": stem,
            "file": stem + ".tzf",
            "downloadFile": fname,
            "format": magic,
            "architecture": arch,
            "chunkMs": cfg["chunk"] * 20,
            "nLanguages": n,
            "languages": codes,
            "gzSize": hf_meta["size"] if use_hf else len(gz),
            "rawSize": len(raw),
            "sha256Gz": hf_meta["lfs"]["oid"] if use_hf else hashlib.sha256(gz).hexdigest(),
            "sha256Raw": hashlib.sha256(raw).hexdigest(),
            "vadOn": vad_on,
            "vadOff": vad_off,
            "paragraphModel": "tinypar",
        }
        packs.append(pack)
        seen_bases = set()
        pack_order = {c for c in codes}
        for k, code in enumerate(codes):
            r = rules.get(code, {})
            base = code.split("-")[0].split("_")[0]
            display, native = VARIANTS.get(code, (EN[base], NATIVE[base]))
            script = SCRIPT_VARIANT.get(code, SCRIPT[base])
            bcp = BCP47.get(code, code.replace("_", "-"))
            is_first_of_base = base not in seen_bases
            seen_bases.add(base)
            default_pack = DEFAULT_PACK.get(base, stem)
            languages.append({
                "code": code,
                "bcp47": bcp,
                "base": base,
                "script": script,
                "displayName": display,
                "nativeName": native,
                "pack": stem,
                "defaultForBase": is_first_of_base and default_pack == stem,
                "ownCharacters": "own" in r,
                "units": r.get("units", "word"),
                "ends": r.get("ends", ""),
                "fullStop": r.get("full_stop", "."),
            })

    # Components: shared runtime assets.
    vad = blob(os.path.join(models, "silero_vad.onnx.gz"), hf)
    vad.update({
        "id": "vad", "file": "silero_vad.onnx", "downloadFile": "silero_vad.onnx.gz",
        "kind": "vad", "required": True,
        "note": "Silero VAD v5/v6 ONNX; upstream uses its 16 kHz weights.",
    })
    lid_raw = gzip.decompress(open(os.path.join(models, "tinylid.bin.gz"), "rb").read())
    lid_info = parse_tinylid(lid_raw)
    lid = blob(os.path.join(models, "tinylid.bin.gz"), hf)
    lid.update({
        "id": "tinylid", "file": "tinylid.bin", "downloadFile": "tinylid.bin.gz",
        "kind": "lid", "requiredFor": ["auto"], **lid_info,
    })
    para_raw = gzip.decompress(open(os.path.join(models, "tinypar.tpar.gz"), "rb").read())
    if para_raw[:5] != b"TPAR4":
        raise ValueError("unexpected tinypar magic")
    para = blob(os.path.join(models, "tinypar.tpar.gz"), hf)
    para.update({
        "id": "tinypar", "file": "tinypar.tpar", "downloadFile": "tinypar.tpar.gz",
        "kind": "paragraph", "optional": True,
        "note": "TPAR4 int4-g64 paragraph / line-break model; optional, enables automatic paragraphing.",
    })
    # LID mapping onto ASR variants.
    all_codes = {l["code"] for l in languages}
    lid_supported = [c for c in lid_info["languages"] if c != "other"]
    lid_to_asr = {}
    asr_languages = []
    for c in lid_supported:
        target = LID_MAP.get(c, c)
        if target in all_codes:
            lid_to_asr[c] = target
            asr_languages.append(c)
    unsupported = [c for c in lid_supported if c not in lid_to_asr]
    lid["toAsr"] = lid_to_asr
    lid["asrSupported"] = sorted(asr_languages)
    lid["asrUnsupported"] = sorted(unsupported)

    catalog = {
        "schema": 1,
        "generated": "tools/build_catalog.py",
        "upstream": {
            "repository": UPSTREAM_REPO,
            "revision": UPSTREAM_REV,
            "modelRepository": HF_REPO,
            "modelRevision": HF_REV,
            "downloadBase": HF_URL,
            "license": "Apache-2.0",
        },
        "components": {"vad": vad, "tinylid": lid, "tinypar": para},
        "packs": packs,
        "languages": languages,
    }
    return catalog


def check_upstream(catalog):
    """Compare registry metadata with the Hugging Face model repository at the pinned revision."""
    ok = True
    paths = [p["downloadFile"] for p in catalog["packs"]]
    paths += [c["downloadFile"] for c in catalog["components"].values()]
    info = hf_paths_info(paths)
    expected = {p["downloadFile"]: p for p in catalog["packs"]}
    expected.update({c["downloadFile"]: c for c in catalog["components"].values()})
    for name, meta in sorted(expected.items()):
        if name not in info:
            print(f"MISSING upstream: {name}"); ok = False; continue
        lfs = info[name].get("lfs") or {}
        size = info[name]["size"]
        if size != meta["gzSize"]:
            print(f"SIZE MISMATCH {name}: catalog {meta['gzSize']} vs HF {size}"); ok = False
        if lfs.get("oid") and lfs["oid"] != meta["sha256Gz"]:
            print(f"SHA MISMATCH {name}: catalog {meta['sha256Gz']} vs HF {lfs['oid']}"); ok = False
    return ok


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--upstream", help="path to an upstream tinyasr checkout")
    ap.add_argument("--write", help="write catalog JSON")
    ap.add_argument("--check", help="compare generated catalog with an existing catalog JSON")
    ap.add_argument("--check-upstream", help="compare a catalog JSON with Hugging Face metadata")
    a = ap.parse_args()
    if a.check_upstream:
        ok = check_upstream(json.load(open(a.check_upstream)))
        print("UPSTREAM CHECK:", "OK" if ok else "FAILED")
        sys.exit(0 if ok else 1)
    if not a.upstream:
        ap.error("--upstream is required unless --check-upstream is used")
    cat = build(a.upstream)
    text = json.dumps(cat, ensure_ascii=False, indent=1) + "\n"
    if a.write:
        os.makedirs(os.path.dirname(a.write), exist_ok=True)
        open(a.write, "w", encoding="utf-8").write(text)
        print(f"wrote {a.write}: {len(cat['packs'])} packs, {len(cat['languages'])} language entries")
    if a.check:
        cur = open(a.check, encoding="utf-8").read()
        if cur != text:
            print("CATALOG DIFFERS from upstream models")
            sys.exit(1)
        print("CATALOG MATCHES upstream models")
    if not a.write and not a.check:
        print(text)


if __name__ == "__main__":
    main()
