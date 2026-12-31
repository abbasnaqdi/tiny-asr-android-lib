#!/usr/bin/env python3
"""Build or verify catalog/tinytranslate-catalog.json from the pinned TinyTranslate upstream.

TinyTranslate (https://github.com/dkaraush/tinytranslate, Apache-2.0) publishes modular
.ttpack.gz packs in its GitHub repository (no Hugging Face repository exists). This tool pins the
upstream commit, downloads/reads every pack once, verifies gzip/raw sizes + SHA-256 and writes the
catalog embedded in the library. The app uses the catalog for downloading, integrity checks and
storage; the library itself never downloads anything.

Usage:
  tools/build_translate_catalog.py [--out catalog/tinytranslate-catalog.json]
      [--hashes /tmp/tt_hashes.json] [--cache DIR] [--check]
"""
import argparse, concurrent.futures, gzip, hashlib, json, os, subprocess, sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
REPOSITORY = "https://github.com/dkaraush/tinytranslate"
REVISION = "7a5531ca12c0712394664dd7dc9f94d888c9a6c5"
DOWNLOAD_BASE = f"https://raw.githubusercontent.com/dkaraush/tinytranslate/{REVISION}/models/"
LICENSE = "Apache-2.0"
MODELS_JSON_SHA256 = "dfd81010a7cd50f313a804b4db97b180924e8bbb1fa12b8d19492a5358c55f4e"

FALLBACK_NAMES = {
    "ca": ("Catalan", "Català"), "mt": ("Maltese", "Malti"), "tl": ("Filipino", "Filipino"),
    "gl": ("Galician", "Galego"), "so": ("Somali", "Soomaali"), "cy": ("Welsh", "Cymraeg"),
    "jv": ("Javanese", "Basa Jawa"), "ps": ("Pashto", "پښتو"), "ne": ("Nepali", "नेपाली"),
}

def sha256_bytes(b):
    return hashlib.sha256(b).hexdigest()

def fetch_models_json(cache_dir):
    os.makedirs(cache_dir, exist_ok=True)
    path = os.path.join(cache_dir, f"models-{REVISION[:12]}.json")
    if not os.path.exists(path):
        url = f"https://raw.githubusercontent.com/dkaraush/tinytranslate/{REVISION}/models/models.json"
        subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", path + ".tmp", url], check=True)
        os.replace(path + ".tmp", path)
    data = open(path, "rb").read()
    return json.loads(data), sha256_bytes(data)

def hash_one(cache_dir, name, size):
    gz = os.path.join(cache_dir, name)
    if not os.path.exists(gz) or os.path.getsize(gz) != size:
        url = DOWNLOAD_BASE + name
        subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", gz + ".tmp", url], check=True)
        os.replace(gz + ".tmp", gz)
    hg = hashlib.sha256(); gz_size = os.path.getsize(gz)
    with open(gz, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            hg.update(b)
    hr = hashlib.sha256(); raw_size = 0
    with gzip.open(gz, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            raw_size += len(b); hr.update(b)
    return name[:-len(".gz")], {"gzSize": gz_size, "rawSize": raw_size, "sha256Gz": hg.hexdigest(), "sha256Raw": hr.hexdigest()}

def load_hashes(cache_dir, entries):
    pre = os.environ.get("TINYTRANSLATE_HASHES")
    if pre and os.path.exists(pre):
        rows = {r["name"]: r for r in json.load(open(pre, encoding="utf-8"))}
        if all(f"{e['file']}" in rows for e in entries):
            return rows
    files = [e["file"] for e in entries]
    sizes = {e["file"]: e.get("size") for e in entries}
    out = {}
    # Manifest sizes are authoritative if present; fall back to cached/HEAD size.
    os.makedirs(cache_dir, exist_ok=True)
    def one(name):
        gz = os.path.join(cache_dir, name)
        if not os.path.exists(gz):
            url = DOWNLOAD_BASE + name
            subprocess.run(["curl", "-fsSL", "--retry", "3", "-o", gz + ".tmp", url], check=True)
            os.replace(gz + ".tmp", gz)
        hg = hashlib.sha256(); gz_size = os.path.getsize(gz)
        with open(gz, "rb") as f:
            for b in iter(lambda: f.read(1 << 20), b""):
                hg.update(b)
        hr = hashlib.sha256(); raw_size = 0
        with gzip.open(gz, "rb") as f:
            for b in iter(lambda: f.read(1 << 20), b""):
                raw_size += len(b); hr.update(b)
        return name, {"gzSize": gz_size, "rawSize": raw_size, "sha256Gz": hg.hexdigest(), "sha256Raw": hr.hexdigest()}
    with concurrent.futures.ThreadPoolExecutor(max_workers=8) as ex:
        for name, meta in ex.map(one, files):
            out[name] = meta
            rows_key = name + ".gz" if name.endswith(".ttpack") else name
            if not name.endswith(".gz"):
                pass
    # Normalize keys to download filename (foo.ttpack.gz) for caller
    return {k: v for k, v in out.items()}

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--out", default=os.path.join(ROOT, "catalog", "tinytranslate-catalog.json"))
    ap.add_argument("--hashes", default=None, help="precomputed /tmp/tt_hashes.json (optional)")
    ap.add_argument("--cache", default=os.path.join("/tmp", "ttcache"))
    ap.add_argument("--check", action="store_true")
    ap.add_argument("--verify", action="store_true", help="fast offline structural verification of the existing catalog")
    args = ap.parse_args()
    if args.verify:
        cat = json.load(open(args.out, encoding="utf-8"))
        up = cat["upstream"]
        assert up["revision"] == REVISION and up["license"] == LICENSE and up["downloadBase"] == DOWNLOAD_BASE
        assert up["modelsJsonSha256"] == MODELS_JSON_SHA256
        assert cat["core"]["id"] == "core"
        langs = cat["languages"]; assets = cat["assets"]; ids = {a["id"] for a in assets}
        assert len(langs) == 82 and len(assets) == 247 and len(ids) == 247, (len(langs), len(assets), len(ids))
        for a in assets:
            assert len(a["sha256Gz"]) == 64 and len(a["sha256Raw"]) == 64 and a["rawSize"] > a["gzSize"] > 0
            assert a.get("downloadBase") == DOWNLOAD_BASE
        for l in langs:
            for suffix in ("", "_in", "_out"):
                assert f"tt_{l['code']}{suffix}" in ids
        print(f"translate catalog OK ({len(langs)} languages, {len(assets)} assets)")
        return
    models, models_sha = fetch_models_json(args.cache)
    if MODELS_JSON_SHA256 and models_sha != MODELS_JSON_SHA256:
        print(f"models.json sha mismatch: {models_sha} != {MODELS_JSON_SHA256}", file=sys.stderr); sys.exit(1)
    entries = []
    for e in models:
        if "file" in e:
            entries.append({"file": e["file"], "size": None})
        for k in ("input_file", "output_file"):
            if k in e:
                entries.append({"file": e[k], "size": None})
    hashes = {}
    if args.hashes and os.path.exists(args.hashes):
        hashes = {r["name"]: r for r in json.load(open(args.hashes, encoding="utf-8"))}
    missing = [e["file"] for e in entries if e["file"] not in hashes]
    if missing:
        rows = load_hashes(args.cache, [e for e in entries if e["file"] in missing])
        for name, meta in rows.items():
            # load_hashes returns raw names; normalize back to download names
            dn = name if name.endswith(".gz") else name + ".gz"
            hashes[dn] = {"name": dn, **meta}
    def asset(aid, download_file, kind):
        h = hashes[download_file]
        raw_file = download_file[:-3]  # strip .gz
        return {
            "id": aid, "file": raw_file, "downloadFile": download_file, "kind": kind,
            "gzSize": h["gzSize"], "rawSize": h["rawSize"],
            "sha256Gz": h["sha256Gz"], "sha256Raw": h["sha256Raw"],
            "downloadBase": DOWNLOAD_BASE,
        }
    # language names from the verified TinyASR catalog when available
    asr_by = {}
    asr_path = os.path.join(ROOT, "catalog", "tinyasr-catalog.json")
    if os.path.exists(asr_path):
        for L in json.load(open(asr_path, encoding="utf-8"))["languages"]:
            for k in (L["code"], L["bcp47"], L["base"]):
                asr_by.setdefault(k.lower(), L)
    core = None
    languages = []
    assets = []
    for e in models:
        if e["file"] == "core.ttpack.gz":
            core = asset("core", "core.ttpack.gz", "core")
            assets.append(core)
            continue
        code = e["file"][:-len(".ttpack.gz")]
        aliases = e["lang"]
        hit = None
        for a in aliases:
            hit = asr_by.get(a.lower())
            if hit: break
        if not hit:
            for a in aliases:
                hit = asr_by.get(a.split("-")[0].lower())
                if hit: break
        if hit:
            display, native = hit["displayName"], hit["nativeName"]
        elif code in FALLBACK_NAMES:
            display, native = FALLBACK_NAMES[code]
        else:
            display, native = code, code
        bcp = next((a for a in aliases if "-" in a), code)
        languages.append({"code": code, "aliases": aliases, "bcp47": bcp, "displayName": display, "nativeName": native})
        assets.extend([
            asset(f"tt_{code}", e["file"], "language"),
            asset(f"tt_{code}_in", e["input_file"], "encoder"),
            asset(f"tt_{code}_out", e["output_file"], "decoder"),
        ])
    # Canonical ordering: core then languages in manifest order (each: pack, in, out)
    catalog = {
        "schema": 1,
        "generated": "tools/build_translate_catalog.py",
        "upstream": {
            "repository": REPOSITORY, "revision": REVISION, "downloadBase": DOWNLOAD_BASE,
            "license": LICENSE, "modelsJsonSha256": models_sha,
        },
        "core": core,
        "languages": languages,
        "assets": assets,
    }
    text = json.dumps(catalog, ensure_ascii=False, indent=1) + "\n"
    if args.check:
        cur = open(args.out, encoding="utf-8").read() if os.path.exists(args.out) else ""
        if cur != text:
            print("translate catalog is out of date", file=sys.stderr); sys.exit(1)
        print(f"translate catalog OK ({len(languages)} languages, {len(assets)} assets)")
        return
    open(args.out, "w", encoding="utf-8").write(text)
    print(f"wrote {args.out}: {len(languages)} languages, {len(assets)} assets, models.json sha256 {models_sha}")

if __name__ == "__main__":
    main()
