#!/usr/bin/env python3
"""Summarize and gate coverage reports (JaCoCo merged XML + Rust llvm-cov summary)."""
import argparse, glob, json, os, sys
import xml.etree.ElementTree as ET

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))


def parse_jacoco(path):
    r = ET.parse(path).getroot()
    counters = {}
    for c in r.findall("counter"):
        t = c.attrib["type"]
        cov = int(c.attrib["covered"]); miss = int(c.attrib["missed"])
        counters[t.lower()] = (cov, cov + miss)
    return counters


def pct(pair):
    if not pair or pair[1] == 0:
        return 0.0
    return round(100.0 * pair[0] / pair[1], 2)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--gate", action="store_true", help="enforce tools/coverage-policy.json floors")
    ap.add_argument("--write", default=os.path.join(ROOT, "build", "reports", "coverage"))
    ap.add_argument("--modules", default="library,sample,rust", help="comma list to summarize/gate (default all)")
    a = ap.parse_args()
    wanted = [m.strip() for m in a.modules.split(",") if m.strip()]
    os.makedirs(a.write, exist_ok=True)
    summary = {}
    for mod in ["library", "sample"]:
        if mod not in wanted:
            continue
        f = os.path.join(ROOT, mod, "build", "reports", "jacoco", "merged", "report.xml")
        if not os.path.exists(f):
            print(f"missing {f}; run ./gradlew :{mod}:jacocoMergedReport")
            continue
        c = parse_jacoco(f)
        summary[mod] = {k: {"percent": pct(v), "covered": v[0], "total": v[1]} for k, v in c.items()}
    rf = os.path.join(a.write, "rust-summary.json")
    if "rust" in wanted and os.path.exists(rf):
        rs = json.load(open(rf))
        summary["rust"] = {k: {"percent": v} if not isinstance(v, dict) else v for k, v in rs.items()}
    # print table
    lines = ["| Module | Metric | Coverage | Covered/Total |", "| --- | --- | --- | --- |"]
    for mod, metrics in summary.items():
        for k in ["instruction", "line", "branch", "method", "function", "region"]:
            if k not in metrics:
                continue
            m = metrics[k]
            c = m.get("covered"); t = m.get("total")
            ct = f"{c}/{t}" if c is not None and t is not None else "-"
            lines.append(f"| {mod} | {k} | {m['percent']:.2f}% | {ct} |")
    table = "\n".join(lines)
    print(table)
    open(os.path.join(a.write, "summary.md"), "w").write("# Coverage Summary\n\n" + table + "\n")
    json.dump(summary, open(os.path.join(a.write, "summary.json"), "w"), indent=1)
    if a.gate:
        policy = json.load(open(os.path.join(ROOT, "tools", "coverage-policy.json")))
        failed = False
        for mod, floors in policy["floor"].items():
            if mod not in wanted:
                continue
            for metric, floor in floors.items():
                got = summary.get(mod, {}).get(metric, {}).get("percent")
                if got is None:
                    print(f"GATE FAIL: {mod}.{metric} missing (floor {floor}%)"); failed = True
                elif got < floor:
                    print(f"GATE FAIL: {mod}.{metric} = {got:.2f}% < floor {floor}%"); failed = True
        target = policy.get("target", {})
        for mod, metrics in summary.items():
            for metric, want in target.items():
                got = metrics.get(metric, {}).get("percent")
                if got is not None and got < want:
                    print(f"TARGET NOT MET (non-blocking note): {mod}.{metric} = {got:.2f}% < target {want}%")
        if failed:
            sys.exit(1)
        print("COVERAGE GATE OK (regression floors; 100% target not yet met where noted)")


if __name__ == "__main__":
    main()
