"""カタカナ語を打ったときに、英語のつづりも候補に出すための辞書を作る。
  build_loan.py <Mozcの辞書フォルダ> <出力>
組は UniDic（BSD）の見出し「ギャラクシー-galaxy」から取る。値段（出にくさ）は Mozc の同じカタカナ語 + DELTA。"""
import sys, re, glob, os, difflib
from collections import defaultdict
import unidic_lite, wordfreq
src, out = sys.argv[1:3]; DELTA = int(os.environ.get('DELTA', 1700)); CAP = 250
s = open(os.path.dirname(unidic_lite.__file__) + '/dicdir/sys.dic', 'rb').read().decode('utf8', 'ignore')
M = defaultdict(set)
for x in set(re.findall(r"(?<![ァ-ヶー])[ァ-ヶー]{2,}-[A-Za-z][A-Za-z'-]+", s)):
    k, e = x.split('-', 1); M[k].add(e.rstrip("-'"))
# 音の骨組み（子音）が合うものだけ残す。ギャラ→guarantee やドイツ語由来の語などを除く
KANA = dict(zip('カキクケコガギグゲゴサシスセソザジズゼゾタチツテトダヂヅデドナニヌネノハヒフヘホバビブベボパピプペポマミムメモラリルレロヤユヨワヲンヴッ', 'kkkkkgggggsssss' 'zzzzz' 'ttttt' 'ddddd' 'nnnnn' 'hhhhh' 'bbbbb' 'ppppp' 'mmmmm' 'rrrrr' 'yyywwnv_'))
SAME = str.maketrans('lvjcqxzhyw', 'rbskkkshyw')
def bone(t): return re.sub(r'(.)\1+', r'\1', t)
def kbone(k): return bone(''.join(KANA.get(c, '') for c in k).replace('_', '').translate(SAME).replace('h', 'f').replace('y', '').replace('w', ''))
RULE = (('tion', 'syn'), ('sion', 'syn'), ('ture', 'tar'), ('ght', 't'), ('sch', 's'), ('sh', 's'), ('ch', 't'), ('ph', 'f'), ('th', 's'), ('ck', 'k'), ('ce', 's'), ('ci', 's'), ('cy', 's'), ('ge', 'z'), ('gi', 'z'), ('gy', 'z'), ('x', 'ks'), ('wr', 'r'), ('kn', 'n'))
ALT = ({}, {'ch': 'k'}, {'ch': 's'}, {'di': 's'}, {'ge': 'ge', 'gi': 'gi'}, {'ti': 's'}, {'th': 't'}, {'du': 's'}, {'z': 'ts'}, {'x': 'k'}, {'tu': 't'})
def ebones(e):  # つづりと音の対応は1つに決まらないので、いくつかの読み方を試す
    for alt in ALT:
        t = e.lower()
        for a, b in alt.items(): t = t.replace(a, b.upper())
        for a, b in RULE: t = t.replace(a, b)
        t = re.sub(r'(?<=[aeiou])r(?![aeiou])', '', t.lower())  # car, power の r は日本語では伸ばす音
        yield bone(re.sub("[aeiou'-]", '', t).translate(SAME).replace('h', 'f').replace('y', '').replace('w', ''))
def alike(k, e): return max(difflib.SequenceMatcher(None, kbone(k), b).ratio() for b in ebones(e))
# 同じカタカナになる英語が複数あるときに優先する語（自作の一覧）
PREFER = dict(x.split(':') for x in open(os.path.dirname(os.path.abspath(__file__)) + '/loan_prefer.txt').read().split())
def english(k):
    es = [e for e in M.get(k, ()) if wordfreq.zipf_frequency(e, 'en') >= 2.0]
    ok = sorted((e for e in es if alike(k, e) > .78), key=lambda e: (e != PREFER.get(k), -round(alike(k, e), 1), -wordfreq.zipf_frequency(e, 'en')))
    if k in PREFER and PREFER[k] not in ok: ok.insert(0, PREFER[k])
    return ok[:1], [e for e in es if e not in ok]
def joined(k):  # スマート+フォン のような組み合わせ
    c = []
    for i in range(3, len(k) - 2):
        if k[i] in 'ァィゥェォャュョッーン': continue
        a, b = english(k[:i])[0], english(k[i:])[0]
        if a and b and a[0].islower() and b[0].islower():
            w = a[0] + b[0]; one = wordfreq.zipf_frequency(w, 'en') >= 2.5
            c.append((min(wordfreq.zipf_frequency(a[0], 'en'), wordfreq.zipf_frequency(b[0], 'en')), w if one else a[0] + ' ' + b[0]))
    return [max(c)[1]] if c and max(c)[0] >= 4.3 else []
have = set(); best = {}
for f in glob.glob(src + '/dictionary0*.txt'):
    for l in open(f):
        r, a, b, c, v = l.rstrip('\n').split('\t')[:5]
        if re.fullmatch('[A-Za-z][A-Za-z -]*', v): have.add((r, v.lower()))
        elif re.fullmatch('[ァ-ヶー]{2,}', v) and (v not in best or int(c) < best[v][3]): best[v] = (r, a, b, int(c))
# Mozc の辞書にカタカナの形がない優先語も足す
for k in PREFER:
    if k not in best: best[k] = (''.join(chr(ord(x) - 96) if 'ァ' <= x <= 'ヶ' else x for x in k), '1851', '1851', 5000)
n = two = 0; drop = []; amb = []
with open(out, 'w') as o:
    for k, (r, a, b, c) in sorted(best.items()):
        ok, no = english(k); drop += [f'{k}-{e}' for e in no]
        if not ok and k not in M: ok = joined(k); two += bool(ok)
        if c < 4600 and len(ok) > 1: amb.append(k + ':' + '/'.join(ok))
        seen = set()
        for i, e in enumerate(ok):
            forms = [e] if e != e.lower() or ' ' in e else [e, e[0].upper() + e[1:]]
            for j, w in enumerate(forms):
                if w in seen or (r, w.lower()) in have: continue
                seen.add(w); o.write(f'{r}\t{a}\t{b}\t{c + DELTA + 300 * i + CAP * j}\t{w}\n'); n += 1
print('カタカナ語', len(best), '組み合わせ', two, '追加', n, '除いた例', drop[::max(1, len(drop) // 40)][:40])
