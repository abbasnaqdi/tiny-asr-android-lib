#!/usr/bin/env python3
"""Build/verify catalog/model-update-manifest.json from the two verified catalogs.

The manifest is hosted in this repo and fetched by the sample app (HTTPS) to discover newer
speech/translation model packs for already installed assets. Assets are addressed by stable ids;
updates carry gz/raw sizes + double SHA-256 and are installed atomically by the app repository.

Usage:
  tools/build_update_manifest.py [--out catalog/model-update-manifest.json] [--version N]
  tools/build_update_manifest.py --check   # fail if the committed manifest is stale
"""
import argparse, json, os, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
ASR_CATALOG = os.path.join(ROOT, "catalog", "tinyasr-catalog.json")
TR_CATALOG = os.path.join(ROOT, "catalog", "tinytranslate-catalog.json")
OUT = os.path.join(ROOT, "catalog", "model-update-manifest.json")
BETA_OUT = os.path.join(ROOT, "catalog", "model-update-manifest-beta.json")
SCHEMA = 1
EPOCH = 1

def asr_asset(id_, file, download, kind, gz, raw, sha_gz, sha_raw):
    return {"id": id_, "file": file, "downloadFile": download, "kind": kind,
            "gzSize": int(gz), "rawSize": int(raw), "sha256Gz": sha_gz, "sha256Raw": sha_raw}

def build(version):
    asr = json.load(open(ASR_CATALOG, encoding="utf-8"))
    tr = json.load(open(TR_CATALOG, encoding="utf-8"))
    speech_assets = []
    for cid in ("vad", "tinylid", "tinypar"):
        c = asr["components"][cid]
        speech_assets.append(asr_asset(c["id"], c["file"], c["downloadFile"], c["kind"], c["gzSize"], c["rawSize"], c["sha256Gz"], c["sha256Raw"]))
    for p in asr["packs"]:
        speech_assets.append(asr_asset(p["id"], p["file"], p["downloadFile"], "pack", p["gzSize"], p["rawSize"], p["sha256Gz"], p["sha256Raw"]))
    tr_assets = []
    for a in tr["assets"]:
        tr_assets.append(asr_asset(a["id"], a["file"], a["downloadFile"], a["kind"], a["gzSize"], a["rawSize"], a["sha256Gz"], a["sha256Raw"]))
    return {
        "schema": SCHEMA,
        "manifestVersion": version,
        "catalogEpoch": EPOCH,
        "generated": "tools/build_update_manifest.py",
        "speech": {
            "repository": asr["upstream"]["repository"],
            "revision": asr["upstream"]["revision"],
            "modelRevision": asr["upstream"]["modelRevision"],
            "downloadBase": asr["upstream"]["downloadBase"],
            "assets": speech_assets,
        },
        "translation": {
            "repository": tr["upstream"]["repository"],
            "revision": tr["upstream"]["revision"],
            "downloadBase": tr["upstream"]["downloadBase"],
            "assets": tr_assets,
        },
    }

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=OUT)
    ap.add_argument("--version", type=int, default=None)
    ap.add_argument("--check", action="store_true")
    a = ap.parse_args()
    existing = None
    if os.path.exists(a.out):
        existing = json.load(open(a.out, encoding="utf-8"))
    if a.check:
        if existing is None:
            print("missing update manifest", file=sys.stderr); sys.exit(1)
        checks = [(a.out, existing)]
        if os.path.abspath(a.out) == os.path.abspath(OUT):
            if not os.path.exists(BETA_OUT):
                print("missing beta update manifest", file=sys.stderr); sys.exit(1)
            checks.append((BETA_OUT, json.load(open(BETA_OUT, encoding="utf-8"))))
        for path, data in checks:
            ver = data.get("manifestVersion", 0)
            exp = build(ver)
            if data != exp:
                print(f"{os.path.basename(path)} is out of date; run tools/build_update_manifest.py --version N", file=sys.stderr); sys.exit(1)
            print(f"update manifest OK ({os.path.basename(path)} version {ver}, {len(exp['speech']['assets'])} speech + {len(exp['translation']['assets'])} translation assets)")
        return
    prev = existing.get("manifestVersion", 0) if existing else 0
    if a.version is None:
        version = prev + 1
    else:
        version = a.version
        if version < 1 or (existing is not None and version <= prev):
            print(f"--version must be >= 1 and greater than existing version {prev}", file=sys.stderr); sys.exit(2)
    text = json.dumps(build(version), ensure_ascii=False, indent=1) + "\n"
    open(a.out, "w", encoding="utf-8").write(text)
    data = json.loads(text)
    print(f"wrote {a.out}: manifestVersion={version}, {len(data['speech']['assets'])} speech + {len(data['translation']['assets'])} translation assets")

if __name__ == "__main__":
    main()
