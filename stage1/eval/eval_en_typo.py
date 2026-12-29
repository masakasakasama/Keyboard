"""英語の打ち間違いを測る。eval_en_typo.py dev|final 実行ファイル en.lm [設定名=値 ...]
 つづり: Wikipedia 由来の誤りの一覧（codespell の dictionary.txt、CC BY-SA 3.0。測定だけに使い、配らない。TYPO_LIST で場所を渡す）
 指: 文中の1語に、隣のキー・抜け・重なり・余分・入れ替わりを1か所入れる（7字以上は2か所も）
 出す数: 自動で直った % / 候補の3番目までに正解 % / 正しい語を壊した %"""
import sys, os, re, random, subprocess, json, zlib
R = ["qwertyuiop", "asdfghjkl", "zxcvbnm"]; O = [0, .5, 1.5]
P = {c: (O[r] + i + .5, r) for r, s in enumerate(R) for i, c in enumerate(s)}
NB = {a: [b for b in P if b != a and abs(P[a][0] - P[b][0]) <= 1.05 and abs(P[a][1] - P[b][1]) <= 1] for a in P}
class E:
    def __init__(s, b, lm): s.p = subprocess.Popen([b, lm], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, bufsize=1)
    def __call__(s, *a): s.p.stdin.write('\t'.join(a) + '\n'); s.p.stdin.flush(); return json.loads(s.p.stdout.readline())
def typo(w, k, r):
    i = r.randrange(1, len(w)) if len(w) > 2 else 0
    if k == '隣': return w[:i] + r.choice(NB[w[i]]) + w[i + 1:]
    if k == '抜け': return w[:i] + w[i + 1:]
    if k == '重なり': return w[:i] + w[i] + w[i:]
    if k == '余分': return w[:i] + r.choice(NB[w[i]]) + w[i:]
    if k == '入替': i = min(i, len(w) - 2); return w[:i] + w[i + 1] + w[i] + w[i + 2:]
    if k == '2か所': return typo(typo(w, r.choice(['隣', '抜け', '入替']), r), r.choice(['隣', '余分']), r)
def sets(split):
    r = random.Random(7 if split == 'dev' else 11); base = os.path.dirname(__file__) + '/../data/'
    out, ok = [], []
    for f in ('en_ewt', 'en_hand'):
        for l in open(f'{base}{f}_{split}.tsv'):
            t = max(l.rstrip('\n').split('\t'), key=len); n = 0
            for m in re.finditer(r"(?<![\w'@./-])[a-z]+(?![\w'@/-])", t):
                w = m.group(); ok.append((t[:m.start()], w))
                if len(w) > 2 and r.random() < .35:
                    k = r.choice(['隣', '隣', '抜け', '重なり', '余分', '入替'] + (['2か所'] if len(w) > 6 else [])); y = typo(w, k, r)
                    if y != w: out.append((k, t[:m.start()], y, w))
    L = []
    for l in open(os.environ['TYPO_LIST']):
        a, b = l.strip().split('->')
        if ',' not in b and a.isalpha() and b.isalpha() and a.islower() and b.islower() and (zlib.crc32(b.encode()) & 1) == (split == 'dev'): L.append((a, b))
    return out, ok, L
if __name__ == '__main__':
    e = E(*sys.argv[2:4])
    for x in sys.argv[4:]: e('set', *x.split('='))
    S, ok, L = sets(sys.argv[1]); cnt = {}; bad = []
    from wordfreq import zipf_frequency as z
    L = [x for x in L if z(x[1], 'en') >= 4 and z(x[0], 'en') < z(x[1], 'en') - 2]; random.Random(1).shuffle(L); S = S + [('つづり', 'i think ', a, b) for a, b in L[:1500]]
    for k, c, y, w in S:
        o = e('word', c, y); au = o['auto'].lower() == w; top = w in [x[0].lower() for x in o['cands'][:3]]
        v = cnt.setdefault(k, [0, 0, 0, 0]); v[0] += 1; v[1] += au; v[2] += top; v[3] += bool(o['auto']) and not au
        if not au: bad.append((k, c[-20:], y, w, o['known'], o['auto'], [x[0] for x in o['cands'][:3]]))
    for k, v in cnt.items(): print(f'{k} {v[0]}問 直った{100*v[1]/v[0]:.1f} 3番目まで{100*v[2]/v[0]:.1f} 別の語に直した{100*v[3]/v[0]:.1f}')
    n = 0; hb = []
    for c, w in ok:
        o = e('word', c, w)
        if o['auto'] and o['auto'].lower() != w: n += 1; hb.append((c[-15:], w, o['auto']))
    print(f'正しい語を壊した {n}/{len(ok)} = {100*n/len(ok):.2f}%', hb[:12])
    O = [x.strip() for x in open(os.path.dirname(__file__) + '/../data/en_oov.txt') if x.strip()]; hv = []
    for w in O:
        for c in ('i asked ', 'We use '):
            o = e('word', c, w); hv += [(w, o['auto'])] if o['auto'] and o['auto'].lower() != w.lower() else []
    print(f'辞書にない語などを勝手に変えた {len(hv)}/{2*len(O)}', hv[:14])
    if os.environ.get('V'): random.Random(3).shuffle(bad); [print(x) for x in bad[:45]]
