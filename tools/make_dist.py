#!/usr/bin/env python3
"""Create distribution AAR variants (universal, per-ABI, bundled-model) and docs/ARTIFACT_SIZES.md."""
import argparse, hashlib, json, os, shutil, sys, urllib.request, zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
CATALOG = os.path.join(ROOT, "catalog", "tinyasr-catalog.json")
BUNDLES = {
    "fa": ["fa.tzf.gz", "silero_vad.onnx.gz", "tinypar.tpar.gz"],
    "en": ["en-ru-uk.tzf.gz", "silero_vad.onnx.gz", "tinypar.tpar.gz"],
    "auto-en-fa": ["fa.tzf.gz", "en-ru-uk.tzf.gz", "silero_vad.onnx.gz", "tinylid.bin.gz", "tinypar.tpar.gz"],
}
ABIS = ["arm64-v8a", "armeabi-v7a", "x86_64"]


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for b in iter(lambda: f.read(1 << 20), b""):
            h.update(b)
    return h.hexdigest()


def fetch_gz(catalog, cache, name):
    meta = {c["downloadFile"]: c for c in catalog["components"].values()}
    meta.update({p["downloadFile"]: p for p in catalog["packs"]})
    item = meta[name]
    os.makedirs(cache, exist_ok=True)
    dst = os.path.join(cache, name)
    if os.path.exists(dst) and sha256(dst) == item["sha256Gz"]:
        return dst
    url = catalog["upstream"]["downloadBase"] + name
    print(f"  downloading {name} …")
    req = urllib.request.Request(url, headers={"User-Agent": "tinyasr-android-dist"})
    tmp = dst + ".tmp"
    with urllib.request.urlopen(req, timeout=120) as r, open(tmp, "wb") as f:
        shutil.copyfileobj(r, f, 1 << 20)
    got = sha256(tmp)
    if got != item["sha256Gz"]:
        os.remove(tmp); raise SystemExit(f"SHA-256 mismatch for {name}: {got} != {item['sha256Gz']}")
    os.replace(tmp, dst)
    return dst


def write_aar(src_aar, out_aar, keep_abis, assets):
    with zipfile.ZipFile(src_aar) as zin, zipfile.ZipFile(out_aar, "w") as zout:
        for info in zin.infolist():
            name = info.filename
            if name.startswith("jni/"):
                abi = name.split("/")[1]
                if abi not in keep_abis:
                    continue
            if assets and name.startswith("assets/"):
                continue
            zout.writestr(info, zin.read(name), compress_type=zipfile.ZIP_DEFLATED)
        for arcname, path in assets.items():
            # .gz models are already compressed: store without recompression
            zout.write(path, arcname, compress_type=zipfile.ZIP_STORED)


def mb(n):
    return f"{n / 1e6:.2f} MB ({n / (1024 * 1024):.2f} MiB)"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--version", default="1.0.0")
    ap.add_argument("--aar", required=True, help="base universal release AAR built by Gradle")
    ap.add_argument("--dist", default=None, help="output dir (default dist/<version>)")
    ap.add_argument("--cache", default=os.path.join(ROOT, "build", "dist-cache"))
    ap.add_argument("--out-doc", default=os.path.join(ROOT, "docs", "ARTIFACT_SIZES.md"))
    ap.add_argument("--skip-bundled", action="store_true")
    a = ap.parse_args()
    version = a.version
    dist = a.dist or os.path.join(ROOT, "dist", version)
    os.makedirs(dist, exist_ok=True)
    catalog = json.load(open(CATALOG, encoding="utf-8"))
    base = os.path.join(dist, f"tinyasr-android-{version}.aar")
    shutil.copyfile(a.aar, base)
    outputs = []  # (filename, abis, bundled list, size)
    outputs.append((os.path.basename(base), "all (universal)", [], os.path.getsize(base)))
    for abi in ABIS:
        name = f"tinyasr-android-{version}-{abi}.aar"
        out = os.path.join(dist, name)
        write_aar(base, out, {abi}, {})
        outputs.append((name, abi, [], os.path.getsize(out)))
    if not a.skip_bundled:
        gz_cache = os.path.join(a.cache, "models")
        for variant, files in BUNDLES.items():
            print(f"==> bundled variant {variant}: {', '.join(files)}")
            assets = {}
            for f in files:
                path = fetch_gz(catalog, gz_cache, f)
                assets[f"assets/models/{f}"] = path
            name = f"tinyasr-android-{version}-{variant}.aar"
            out = os.path.join(dist, name)
            write_aar(base, out, set(ABIS), assets)
            outputs.append((name, "all (universal)", files, os.path.getsize(out)))
    # checksums
    with open(os.path.join(dist, "SHA256SUMS"), "w") as f:
        for name, _, _, _ in outputs:
            f.write(f"{sha256(os.path.join(dist, name))}  {name}\n")
    shutil.copyfile(os.path.join(dist, "SHA256SUMS"), os.path.join(dist, f"tinyasr-android-{version}-SHA256SUMS.txt"))

    # ---- collect native + artifact sizes for the report
    upstream_path = os.path.join(ROOT, "build", "reports", "upstream-sizes.json")
    upstream = json.load(open(upstream_path)) if os.path.exists(upstream_path) else None
    jni = {}
    with zipfile.ZipFile(base) as z:
        for info in z.infolist():
            parts = info.filename.split("/")
            if len(parts) == 3 and parts[0] == "jni" and parts[2] == "libtinyasr.so":
                jni[parts[1]] = info.file_size
    committed = {abi: os.path.getsize(os.path.join(ROOT, "library", "src", "main", "jniLibs", abi, "libtinyasr.so")) for abi in ABIS}
    host = os.path.join(ROOT, "native", "target", "release", "libtinyasr.so")
    host_size = os.path.getsize(host) if os.path.exists(host) else None
    base_size = os.path.getsize(base)

    lines = []
    lines.append("# Artifact and Binary Sizes\n")
    lines.append(f"Measured by `./build.sh` (`tools/make_dist.py`, `tools/measure-upstream.sh`) for version "
                 f"`{version}` on 2026-12-31 (release builds, NDK r28c, rustup 1.101.0, jni 0.22.5). "
                 "Sizes are uncompressed bytes; MB = 1,000,000 bytes, MiB = 1,048,576 bytes.\n")
    lines.append("## Upstream TinyASR static library (`libtinyasr.a`)\n")
    lines.append("Built from vendored `native/third_party/tinyasr` (commit `c2e03f2`) with "
                 "`cargo build --release --features c-api` (the upstream engine itself; staticlib).\n")
    if upstream:
        for k, label in [("host_x86_64", "Host x86_64 (JVM tests)"), ("arm64-v8a", "Android arm64-v8a"),
                         ("armeabi-v7a", "Android armeabi-v7a (+NEON)"), ("x86_64", "Android x86_64")]:
            n = upstream["sizes"].get(k)
            if n: lines.append(f"- **{label}**: {mb(n)}")
    else:
        lines.append("_Run `tools/measure-upstream.sh` to populate this section._")
    lines.append("\n## Native JNI shared library (`libtinyasr.so` — this project's Rust wrapper + linked engine)\n")
    lines.append("| ABI | Committed `jniLibs` (unstripped) | Packaged in AAR (AGP-stripped) |")
    lines.append("| --- | --- | --- |")
    if host_size: lines.append(f"| Host x86_64 (JVM tests, not packaged) | {mb(host_size)} | — |")
    for abi, label in [("arm64-v8a", "Android arm64-v8a"), ("armeabi-v7a", "Android armeabi-v7a"), ("x86_64", "Android x86_64")]:
        lines.append(f"| {label} | {mb(committed[abi])} | {mb(jni.get(abi, 0))} |")
    total_committed = sum(committed.values())
    total_packaged = sum(jni.values())
    lines.append(f"| **All 3 ABIs combined** | **{mb(total_committed)}** | **{mb(total_packaged)}** |")
    lines.append("\n## Library artifacts (AAR)\n")
    lines.append(f"Base AAR (universal, model-free): **{mb(base_size)}**. Outputs are written to `dist/{version}/`.\n")
    lines.append("| Artifact | CPU ABIs | Bundled models (assets/models/) | Size |")
    lines.append("| --- | --- | --- | --- |")
    for name, abis, models, size in outputs:
        m = ", ".join(models) if models else "— (models downloaded or supplied by the app)"
        lines.append(f"| `{name}` | {abis} | {m} | {mb(size)} |")
    lines.append("\nBundled variants are universal (all 3 ABIs). At runtime the library checks "
                 "`assets/models/<downloadFile>` first and installs the bundled asset offline with SHA-256 "
                 "verification before any network download; the model-free AAR downloads from the pinned "
                 "Hugging Face revision or accepts `ModelManager.installFromUrl/installFromFile/…` and "
                 "`TinyAsrConfig.modelFiles`.\n")
    lines.append(f"Checksums: `dist/{version}/SHA256SUMS`.\n")
    open(a.out_doc, "w").write("\n".join(lines))
    print(f"\n==> Distribution artifacts in {dist}")
    for name, abis, models, size in outputs:
        print(f"  {name:48s} {mb(size):26s} [{abis}{' + ' + str(len(models)) + ' models' if models else ''}]")
    print(f"==> Sizes report written to {a.out_doc}")


if __name__ == "__main__":
    main()
