#!/usr/bin/env python3
"""Prepare /data/local/tmp/tinyasr assets for instrumented tests (models + .meta + samples + codecs + tinypar gz)."""
import argparse, gzip, hashlib, json, os, shutil, subprocess, sys, urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CATALOG = os.path.join(ROOT, "catalog", "tinyasr-catalog.json")
CACHE = os.path.expanduser("~/.cache/tinyasr-android")
MODELS = ["fa", "en-ru-uk", "vad", "tinylid", "tinypar"]


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=os.path.join(ROOT, "build", "device-assets"))
    ap.add_argument("--cache", default=CACHE)
    a = ap.parse_args()
    cat = json.load(open(CATALOG, encoding="utf-8"))
    out_models = os.path.join(a.out, "models")
    out_samples = os.path.join(a.out, "samples", "en")
    os.makedirs(out_models, exist_ok=True)
    os.makedirs(out_samples, exist_ok=True)
    os.makedirs(os.path.join(a.out, "samples", "fa"), exist_ok=True)
    assets = {p["id"]: p for p in cat["packs"]}
    for cid, c in cat["components"].items():
        assets[cid] = c
    for aid in MODELS:
        meta = assets[aid]
        src = os.path.join(a.cache, "models", meta["file"])
        if not os.path.isfile(src):
            print(f"missing cached model {src}; run tools/fetch_test_assets.py smoke", file=sys.stderr); sys.exit(1)
        if sha256_file(src) != meta["sha256Raw"]:
            print(f"cache raw sha mismatch for {aid}", file=sys.stderr); sys.exit(1)
        dst = os.path.join(out_models, meta["file"])
        if os.path.exists(dst): os.remove(dst)
        try:
            os.link(src, dst)
        except OSError:
            shutil.copyfile(src, dst)
        with open(os.path.join(out_models, meta["file"] + ".meta"), "w") as f:
            json.dump({"id": aid, "sha256Gz": meta["sha256Gz"], "sha256Raw": meta["sha256Raw"],
                       "revision": cat["upstream"]["modelRevision"]}, f)
    # tinypar distribution gz (for installFromFile on device)
    tp = assets["tinypar"]
    gz_path = os.path.join("build", "device-assets", "tinypar.tpar.gz")
    gz_path = os.path.join(a.out, "tinypar.tpar.gz")
    if not (os.path.exists(gz_path) and sha256_file(gz_path) == tp["sha256Gz"]):
        url = cat["upstream"]["downloadBase"] + tp["downloadFile"]
        print("downloading", url)
        req = urllib.request.Request(url, headers={"User-Agent": "tinyasr-android-fetch"})
        with urllib.request.urlopen(req, timeout=120) as r, open(gz_path + ".tmp", "wb") as f:
            shutil.copyfileobj(r, f)
        if sha256_file(gz_path + ".tmp") != tp["sha256Gz"]:
            print("tinypar gz sha mismatch", file=sys.stderr); sys.exit(1)
        os.replace(gz_path + ".tmp", gz_path)
    # TinyTranslate packs (core + fa/en + inputs/outputs) for library/Android translation tests
    tcat_path = os.path.join(ROOT, "catalog", "tinytranslate-catalog.json")
    if os.path.isfile(tcat_path):
        tcat = json.load(open(tcat_path, encoding="utf-8"))
        out_tr = os.path.join(a.out, "translate")
        os.makedirs(out_tr, exist_ok=True)
        for asset in tcat["assets"]:
            if asset["id"] not in ("core", "tt_fa", "tt_fa_in", "tt_fa_out", "tt_en", "tt_en_in", "tt_en_out"):
                continue
            src = os.path.join(a.cache, "translate", asset["file"])
            if not os.path.isfile(src):
                print(f"missing cached translate model {src}; run tools/fetch_test_assets.py translate fa en", file=sys.stderr); sys.exit(1)
            if sha256_file(src) != asset["sha256Raw"]:
                print(f"cache raw sha mismatch for translate {asset['id']}", file=sys.stderr); sys.exit(1)
            for target_dir in (out_tr, out_models):
                dst_dir = os.path.join(target_dir, asset["file"])
                if os.path.exists(dst_dir):
                    os.remove(dst_dir)
                try:
                    os.link(src, dst_dir)
                except OSError:
                    shutil.copyfile(src, dst_dir)
            with open(os.path.join(out_models, asset["file"] + ".meta"), "w") as f:
                json.dump({"id": asset["id"], "sha256Gz": asset["sha256Gz"], "sha256Raw": asset["sha256Raw"],
                           "revision": tcat["upstream"]["revision"]}, f)
    # samples
    for lang in ["en", "fa"]:
        d = os.path.join(a.out, "samples", lang)
        os.makedirs(d, exist_ok=True)
        for ext in ["wav", "txt", "json"]:
            src = os.path.join(a.cache, "samples", lang, f"{lang}_0.{ext}")
            if os.path.isfile(src):
                shutil.copyfile(src, os.path.join(d, f"{lang}_0.{ext}"))
    wav = os.path.join(out_samples, "en_0.wav")
    ffmpeg = shutil.which("ffmpeg")
    if not ffmpeg:
        print("ffmpeg not found; cannot create codec fixtures", file=sys.stderr); sys.exit(1)
    for ext, args in {
        "m4a": ["-c:a", "aac", "-b:a", "96k"],
        "mp3": ["-c:a", "libmp3lame", "-b:a", "96k"],
        "ogg": ["-c:a", "libopus", "-b:a", "64k"],
        "flac": ["-c:a", "flac"],
    }.items():
        dst = os.path.join(out_samples, f"en_0.{ext}")
        subprocess.run([ffmpeg, "-hide_banner", "-loglevel", "error", "-y", "-i", wav, "-ac", "1", "-ar", "16000", *args, dst], check=True)
    print("device assets ready in", a.out)


if __name__ == "__main__":
    main()
