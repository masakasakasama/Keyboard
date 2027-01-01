"""予測と変換の回帰セットを実際のエンジンで測る。

使い方: python3 predict_eval.py libkbdmozc.so assets [--dump]
--dump は1件ずつの結果も書き出す。
合格: chat/casual/work/name/mixed は1番目、prefix は上位3つ、next は上位5つ、
context/homophone（前からある問題）は1番目。
"""
import json, subprocess, sys, tempfile
from collections import Counter
from conversion_gate import parse_output, HERE

TOP = {"prefix": 3, "next": 5}
# 下回ったら失敗にする合格数（2027-01-01 に測った値）。良くなったら引き上げる
MINIMUM = {"chat": 42, "casual": 47, "work": 46, "name": 31, "mixed": 30, "prefix": 44,
           "next": 32, "casual117": 211, "context": 147, "homophone": 183}


def load():
    cases = []
    for l in (HERE / "predict_set.tsv").read_text(encoding="utf-8").splitlines()[1:]:
        kind, ctx, typed, want = l.split("\t")
        cases.append((kind, ctx, typed, want.split("|")))
    for name, rows in (("casual117", (HERE / "casual.tsv").read_text(encoding="utf-8").splitlines()[1:]),
                       ("context", (HERE / "context.tsv").read_text(encoding="utf-8").splitlines()[1:]),
                       ("homophone", (HERE / "homophone.tsv").read_text(encoding="utf-8").splitlines()[1:])):
        for l in rows:
            if l.startswith("#") or not l:
                continue
            f = l.split("\t")
            ctx, typed, want = f if len(f) == 3 else ("", *f)
            cases.append((name, ctx, typed, want.split("|")))
    return cases


def ok(kind, got, want):
    if kind == "next":
        return any(g.startswith(w) for g in got[:5] for w in want)
    return any(w in got[: TOP.get(kind, 1)] for w in want)


def main():
    lib, assets = sys.argv[1:3]
    dump = "--dump" in sys.argv
    cases = load()
    cmds, at = ["ja\tlevel\t10"], []
    for kind, ctx, typed, _ in cases:
        cmds += ["ja\tnew", "ja\tfix\t1", f"ja\tcontext\t{ctx}"]
        cmds.append(f"ja\tahead\t{ctx}\t1" if kind == "next" else f"ja\ttype\t{typed}")
        i = len(cmds) - 1
        cmds.append("ja\tcancel")
        at.append(i)
    with tempfile.TemporaryDirectory() as d:
        p = subprocess.run(["java", HERE / "ConversionProbe.java", lib, assets, d], input="\n".join(cmds) + "\n",
                           stdout=subprocess.PIPE, encoding="utf-8", timeout=900, check=True)
    res = parse_output(p.stdout, cmds)
    total, passed = Counter(), Counter()
    for (kind, ctx, typed, want), i in zip(cases, at):
        o = res[i][1]
        got = o.get("next" if kind == "next" else "cands", [])
        good = ok(kind, got, want)
        total[kind] += 1
        passed[kind] += good
        row = {"k": kind, "c": ctx, "t": typed, "w": want, "g": got[:6], "ok": int(good)}
        if dump:
            print("PRED " + json.dumps(row, ensure_ascii=False, separators=(",", ":")))
    for k in total:
        print(f"SCORE {k}: {passed[k]}/{total[k]}")
    print(f"SCORE all: {sum(passed.values())}/{sum(total.values())}")
    low = [f"{k}: {passed[k]} < {n}" for k, n in MINIMUM.items() if passed[k] < n]
    if low:
        raise SystemExit("予測の回帰: " + ", ".join(low))


if __name__ == "__main__":
    main()
