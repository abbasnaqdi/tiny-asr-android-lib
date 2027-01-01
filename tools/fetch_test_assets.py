#!/usr/bin/env python3
"""Fetch pinned test assets for tinyasr-android development/CI.

Models come from the pinned Hugging Face revision (SHA-256 verified against the catalog).
Speech clips come from Google FLEURS (CC BY 4.0) using HTTP Range requests on the per-language
test tar.gz so only a few megabytes are transferred per language.

Usage:
  tools/fetch_test_assets.py models en-ru-uk fa tinylid vad tinypar
  tools/fetch_test_assets.py samples en fa ca ja zh de ar hi
  tools/fetch_test_assets.py translate fa en      # TinyTranslate core + packs for both directions
  tools/fetch_test_assets.py smoke                 # models + samples used by default tests
Options: --dest DIR (default ~/.cache/tinyasr-android), --max-samples N (default 2),
         --max-seconds S (default 10), --range-bytes N (default 6_000_000)
"""
import argparse, gzip, hashlib, io, json, os, struct, sys, urllib.request, wave, zlib

HF = "https://huggingface.co/datasets/google/fleurs/resolve/main/data/{cfg}/audio/test.tar.gz"
TSV = "https://huggingface.co/datasets/google/fleurs/resolve/main/data/{cfg}/test.tsv"
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CATALOG = os.path.join(ROOT, "catalog", "tinyasr-catalog.json")

TRANSLATE_CATALOG = os.path.join(ROOT, "catalog", "tinytranslate-catalog.json")

FLEURS = {
    "en": "en_us", "fa": "fa_ir", "ja": "ja_jp", "zh": "cmn_hans_cn", "de": "de_de",
    "fr": "fr_fr", "ar": "ar_eg", "hi": "hi_in", "ru": "ru_ru", "es": "es_419", "ko": "ko_kr",
    "yue": "yue_hant_hk", "uz": "uz_uz", "tr": "tr_tr", "it": "it_it", "pt": "pt_br",
    "nl": "nl_nl", "pl": "pl_pl", "uk": "uk_ua", "sv": "sv_se", "vi": "vi_vn", "th": "th_th",
    "id": "id_id", "ms": "ms_my", "he": "he_il", "el": "el_gr", "cs": "cs_cz", "ro": "ro_ro",
    "hu": "hu_hu", "fi": "fi_fi", "da": "da_dk", "no": "nb_no", "bg": "bg_bg", "bn": "bn_in",
    "ta": "ta_in", "te": "te_in", "ml": "ml_in", "mr": "mr_in", "ur": "ur_pk", "gu": "gu_in",
    "kn": "kn_in", "pa": "pa_in", "or": "or_in", "as": "as_in", "si": "si_lk", "ne": "ne_np",
    "sw": "sw_ke", "ca": "ca_es", "tl": "fil_ph", "my": "my_mm", "km": "km_kh", "lo": "lo_la",
    "mn": "mn_mn", "kk": "kk_kz", "ky": "ky_kg", "az": "az_az", "ba": "ba_ru", "be": "be_by",
    "sq": "sq_al", "hy": "hy_am", "ka": "ka_ge", "mk": "mk_mk", "sr": "sr_rs", "sl": "sl_si",
    "hr": "hr_hr", "bs": "bs_ba", "sk": "sk_sk", "lt": "lt_lt", "lv": "lv_lv", "et": "et_ee",
    "is": "is_is", "af": "af_za", "am": "am_et", "tg": "tg_tj", "tk": None, "tt": None,
    "ckb": "ckb_iq", "ku": "ckb_iq", "sr_latn": "sr_rs", "uz-Cyrl": "uz_uz",
}


def load_catalog():
    return json.load(open(CATALOG, encoding="utf-8"))


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def fetch_models(dest, ids, catalog):
    models = os.path.join(dest, "models")
    os.makedirs(models, exist_ok=True)
    assets = {}
    for p in catalog["packs"]:
        assets[p["id"]] = (p["file"], p["downloadFile"], p["sha256Gz"], p["sha256Raw"], p["rawSize"])
    for k, c in catalog["components"].items():
        assets[c["id"]] = (c["file"], c["downloadFile"], c["sha256Gz"], c["sha256Raw"], c["rawSize"])
    if ids == ["all"]:
        ids = list(assets)
    for aid in ids:
        if aid not in assets:
            print(f"unknown asset {aid}", file=sys.stderr); sys.exit(2)
        raw_name, dl_name, sha_gz, sha_raw, raw_size = assets[aid]
        final = os.path.join(models, raw_name)
        if os.path.exists(final) and os.path.getsize(final) == raw_size and sha256_file(final) == sha_raw:
            print(f"ok (cached) {aid}: {final}")
            continue
        url = catalog["upstream"]["downloadBase"] + dl_name
        print(f"downloading {aid}: {url}")
        req = urllib.request.Request(url, headers={"User-Agent": "tinyasr-android-fetch"})
        tmp_gz = final + ".part.gz"
        h = hashlib.sha256()
        with urllib.request.urlopen(req, timeout=120) as r, open(tmp_gz, "wb") as f:
            while True:
                b = r.read(1 << 20)
                if not b:
                    break
                h.update(b); f.write(b)
        if h.hexdigest() != sha_gz:
            os.remove(tmp_gz)
            print(f"SHA mismatch for {aid}: {h.hexdigest()} != {sha_gz}", file=sys.stderr); sys.exit(1)
        tmp_raw = final + ".installing"
        h2 = hashlib.sha256(); n = 0
        with gzip.open(tmp_gz, "rb") as g, open(tmp_raw, "wb") as f:
            while True:
                b = g.read(1 << 20)
                if not b:
                    break
                h2.update(b); f.write(b); n += len(b)
        os.remove(tmp_gz)
        if h2.hexdigest() != sha_raw or n != raw_size:
            os.remove(tmp_raw)
            print(f"RAW SHA mismatch for {aid}", file=sys.stderr); sys.exit(1)
        os.replace(tmp_raw, final)
        print(f"installed {aid}: {final} ({n} bytes)")


def http_get(url, headers=None, timeout=60):
    req = urllib.request.Request(url, headers={"User-Agent": "tinyasr-android-fetch", **(headers or {})})
    return urllib.request.urlopen(req, timeout=timeout)


def read_tsv(cfg, cache_dir):
    os.makedirs(cache_dir, exist_ok=True)
    path = os.path.join(cache_dir, f"{cfg}.tsv")
    if not os.path.exists(path):
        with http_get(TSV.format(cfg=cfg)) as r, open(path + ".tmp", "wb") as f:
            f.write(r.read())
        os.replace(path + ".tmp", path)
    out = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            p = line.rstrip("\n").split("\t")
            if len(p) >= 3:
                out[p[1]] = p[2]
    return out


def tar_members_from_partial(raw_gz, max_bytes):
    """Yield (name, bytes) for complete tar members decompressed from the first max_bytes of a tar.gz."""
    d = zlib.decompressobj(16 + zlib.MAX_WBITS)
    data = d.decompress(raw_gz, max_bytes)
    pos = 0
    while pos + 512 <= len(data):
        hdr = data[pos:pos + 512]
        if hdr[:100] == b"\0" * 100:
            break
        name = hdr[:100].split(b"\0", 1)[0].decode("utf-8", "replace")
        try:
            size = int(hdr[124:136].split(b"\0", 1)[0].strip() or b"0", 8)
        except ValueError:
            break
        start = pos + 512
        end = start + size
        if end > len(data):
            break
        yield name, data[start:end]
        pos = start + ((size + 511) // 512) * 512


def trim_wav(wav_bytes, max_seconds):
    """Decode a FLEURS WAV (16 kHz mono, PCM16 or float32), trim to max_seconds, return PCM16 WAV bytes."""
    import array, struct
    data = wav_bytes
    if data[:4] != b"RIFF" or data[8:12] != b"WAVE":
        raise ValueError("not a RIFF/WAVE file")
    pos = 12
    fmt = None
    pcm = None
    while pos + 8 <= len(data):
        cid = data[pos:pos + 4]
        size = struct.unpack_from("<I", data, pos + 4)[0]
        body = data[pos + 8:pos + 8 + size]
        if cid == b"fmt ":
            fmt = struct.unpack_from("<HHIIHH", body, 0)
        elif cid == b"data":
            pcm = body
        pos += 8 + size + (size & 1)
    if fmt is None or pcm is None:
        raise ValueError("missing fmt/data chunk")
    tag, channels, rate, _, _, bits = fmt
    if rate != 16000:
        raise ValueError(f"unexpected sample rate {rate}")
    if tag == 3 and bits == 32:
        n = len(pcm) // 4
        floats = struct.unpack_from(f"<{n}f", pcm, 0)
        samples = [max(-32768, min(32767, int(v * 32767.0))) for v in floats]
    elif tag == 1 and bits == 16:
        a = array.array("h"); a.frombytes(pcm); samples = list(a)
    else:
        raise ValueError(f"unsupported wav format tag={tag} bits={bits}")
    if channels > 1:
        samples = [sum(samples[i:i + channels]) // channels for i in range(0, len(samples), channels)]
    max_n = int(max_seconds * rate)
    samples = samples[:max_n]
    out_samples = array.array("h", samples)
    out = io.BytesIO()
    with wave.open(out, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(16000)
        w.writeframes(out_samples.tobytes())
    return out.getvalue(), len(samples) / 16000.0


def fetch_samples(dest, langs, max_samples, max_seconds, range_bytes):
    samples_dir = os.path.join(dest, "samples")
    tsv_dir = os.path.join(dest, "tsv")
    manifest_path = os.path.join(samples_dir, "manifest.json")
    os.makedirs(samples_dir, exist_ok=True)
    manifest = json.load(open(manifest_path)) if os.path.exists(manifest_path) else {}
    for lang in langs:
        cfg = FLEURS.get(lang)
        if not cfg:
            print(f"no FLEURS mapping for {lang}, skipping", file=sys.stderr); continue
        outdir = os.path.join(samples_dir, lang)
        if lang in manifest and all(os.path.exists(os.path.join(outdir, f)) for f in manifest[lang]["files"]):
            print(f"ok (cached samples) {lang}: {manifest[lang]['files']}")
            continue
        tsv = read_tsv(cfg, tsv_dir)
        url = HF.format(cfg=cfg)
        print(f"fetching {lang} ({cfg}) partial test archive…")
        req = urllib.request.Request(url, headers={"User-Agent": "tinyasr-android-fetch", "Range": f"bytes=0-{range_bytes}"})
        with urllib.request.urlopen(req, timeout=120) as r:
            raw = r.read()
        os.makedirs(outdir, exist_ok=True)
        picked = []
        for name, payload in tar_members_from_partial(raw, 64 * 1024 * 1024):
            base = os.path.basename(name)
            if not base.endswith(".wav") or base not in tsv:
                continue
            try:
                wav, dur = trim_wav(payload, max_seconds)
            except Exception as e:
                print(f"  skip {base}: {e}"); continue
            if dur < 1.0:
                continue
            idx = len(picked)
            fn = f"{lang}_{idx}.wav"
            open(os.path.join(outdir, fn), "wb").write(wav)
            open(os.path.join(outdir, f"{lang}_{idx}.txt"), "w", encoding="utf-8").write(tsv[base])
            meta = {"file": fn, "transcript": tsv[base], "seconds": round(dur, 2), "source": f"FLEURS {cfg} test/{base}", "license": "CC BY 4.0 (Google FLEURS)"}
            open(os.path.join(outdir, f"{lang}_{idx}.json"), "w", encoding="utf-8").write(json.dumps(meta, ensure_ascii=False, indent=1))
            picked.append(meta)
            if len(picked) >= max_samples:
                break
        if not picked:
            print(f"  no usable clip found for {lang}", file=sys.stderr); continue
        manifest[lang] = {"config": cfg, "files": [m["file"] for m in picked], "clips": picked}
        print(f"  got {len(picked)} clip(s): " + ", ".join(f"{m['file']} ({m['seconds']}s)" for m in picked))
    os.makedirs(samples_dir, exist_ok=True)
    json.dump(manifest, open(manifest_path, "w", encoding="utf-8"), ensure_ascii=False, indent=1)


def fetch_translate(dest, langs):
    cat = json.load(open(TRANSLATE_CATALOG, encoding="utf-8"))
    assets = {a["id"]: a for a in cat["assets"]}
    ids = ["core"]
    for lang in langs:
        info = next((l for l in cat["languages"] if l["code"] == lang or lang in l["aliases"]), None)
        if not info:
            print(f"unknown translate language {lang}", file=sys.stderr); sys.exit(2)
        ids.extend([info["code"], info["code"] + "_in", info["code"] + "_out"])
    outdir = os.path.join(dest, "translate")
    os.makedirs(outdir, exist_ok=True)
    for aid in ids:
        if aid not in assets:
            print(f"unknown translate asset {aid}", file=sys.stderr); sys.exit(2)
        a = assets[aid]
        final = os.path.join(outdir, a["file"])
        if os.path.exists(final) and os.path.getsize(final) == a["rawSize"] and sha256_file(final) == a["sha256Raw"]:
            print(f"ok (cached translate) {aid}: {final}")
            continue
        url = cat["upstream"]["downloadBase"] + a["downloadFile"]
        print(f"downloading translate {aid}: {url}")
        req = urllib.request.Request(url, headers={"User-Agent": "tinyasr-android-fetch"})
        tmp_gz = final + ".part.gz"
        h = hashlib.sha256()
        with urllib.request.urlopen(req, timeout=120) as r, open(tmp_gz, "wb") as f:
            while True:
                b = r.read(1 << 20)
                if not b:
                    break
                h.update(b); f.write(b)
        if h.hexdigest() != a["sha256Gz"]:
            os.remove(tmp_gz); print(f"SHA mismatch for translate {aid}", file=sys.stderr); sys.exit(1)
        tmp_raw = final + ".installing"
        h2 = hashlib.sha256(); n = 0
        with gzip.open(tmp_gz, "rb") as g, open(tmp_raw, "wb") as f:
            while True:
                b = g.read(1 << 20)
                if not b:
                    break
                h2.update(b); f.write(b); n += len(b)
        os.remove(tmp_gz)
        if n != a["rawSize"] or h2.hexdigest() != a["sha256Raw"]:
            os.remove(tmp_raw); print(f"RAW SHA mismatch for translate {aid}", file=sys.stderr); sys.exit(1)
        os.replace(tmp_raw, final)
        print(f"installed translate {aid}: {final} ({n} bytes)")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("kind", choices=["models", "samples", "smoke", "translate"])
    ap.add_argument("items", nargs="*")
    ap.add_argument("--dest", default=os.path.expanduser("~/.cache/tinyasr-android"))
    ap.add_argument("--max-samples", type=int, default=2)
    ap.add_argument("--max-seconds", type=float, default=10)
    ap.add_argument("--range-bytes", type=int, default=6_000_000)
    a = ap.parse_args()
    cat = load_catalog()
    if a.kind == "smoke":
        fetch_models(a.dest, ["en-ru-uk", "fa", "vad", "tinylid", "tinypar"], cat)
        fetch_samples(a.dest, ["en", "fa", "ca"], a.max_samples, a.max_seconds, a.range_bytes)
    elif a.kind == "models":
        fetch_models(a.dest, a.items or ["en-ru-uk", "fa", "vad", "tinylid", "tinypar"], cat)
    elif a.kind == "translate":
        fetch_translate(a.dest, a.items or ["fa", "en"])
    else:
        fetch_samples(a.dest, a.items, a.max_samples, a.max_seconds, a.range_bytes)


if __name__ == "__main__":
    main()
