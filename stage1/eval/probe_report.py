"""調査用: 実際のエンジンに入力を流して、今の候補を書き出す（マージしない）。"""
import json, subprocess, sys, tempfile
from pathlib import Path
from conversion_gate import casual_cases, parse_output, HERE
lib, assets = map(Path, sys.argv[1:])
cases = casual_cases(HERE / "casual.tsv")
daily = ["きょうはなんじにかえる", "あしたのよていは", "いまでんしゃにのった", "ありがとうございます", "よろしくおねがいします", "おつかれさまです", "せっていこうもくがわかりづらい", "かてごりもみにくいし", "もじとかをいれたあとのよそくがごみ", "こればいいの", "はねだとえるえーのひこうきのじかん", "どいつにいきたい", "けっこんしき", "しんかんせんのよやく"]
prefixes = ["おつ", "おつか", "よろ", "よろし", "あり", "ありが", "あした", "きょう", "いま", "なん", "もう", "だい", "それ", "わかっ", "おね"]
contexts = ["今日は", "明日", "ありがとう", "よろしく", "お疲れ様", "駅に", "今電車", "何時に", "これは", "勝手に", "文字を入れた後の", "予定は", "会議の", "ホテルを予約", "ドイツに"]
cmds = ["ja\tlevel\t10"]
def run(*c):
    cmds.extend(c); return len(cmds) - 1
marks = []
def reset(): run("ja\tnew", "ja\tfix\t1", "ja\tcontext\t")
for reading, expected in cases:
    reset(); marks.append(("case", reading, expected, run(f"ja\ttype\t{reading}"))); run("ja\tcancel")
for r in daily:
    reset(); marks.append(("daily", r, None, run(f"ja\ttype\t{r}"))); run("ja\tcancel")
for r in prefixes:
    reset(); marks.append(("prefix", r, None, run(f"ja\ttype\t{r}"))); run("ja\tcancel")
for c in contexts:
    reset(); marks.append(("next", c, None, run(f"ja\tahead\t{c}\t6")))
with tempfile.TemporaryDirectory() as d:
    p = subprocess.run(["java", HERE / "ConversionProbe.java", lib, assets, d], input="\n".join(cmds) + "\n", stdout=subprocess.PIPE, encoding="utf-8", timeout=600, check=True)
res = parse_output(p.stdout, cmds)
for kind, text, expected, i in marks:
    o = res[i][1]
    if kind == "next":
        print("PROBE", kind, text, json.dumps({"next": o.get("next", [])[:6], "long": o.get("long", [])[:4]}, ensure_ascii=False))
    else:
        c = o.get("cands", [])[:5]
        if kind != "case" or (c or [text])[0] not in expected:
            print("PROBE", kind, text, json.dumps(c, ensure_ascii=False), "want=" + "|".join(expected) if expected else "")
