"""ドイツ語の予測と直しを測る。 eval_de.py <en_main> <de.lm> <文ファイル> <文の数> [名前=値,...] [間違いの一覧を出すなら v]
指は、キーの真ん中から決まった大きさでずれるとして作った模擬（本物の指ではない）"""
import sys, re, random, json, subprocess
from multiprocessing import Pool
b, lm, path, n = sys.argv[1:5]; par = sys.argv[5] if len(sys.argv) > 5 else ''; v = sys.argv[6:] == ['v']
R = ["qwertzuiop}", "asdfghjkl|{", "yxcvbnm~"]; P = {c: (i + (1.5 if r == 2 else 0) + .5, (r + .5) * 1.4) for r, s in enumerate(R) for i, c in enumerate(s)}
low = lambda s: ''.join(chr(ord(c) + 32) if 'A' <= c <= '^' else c for c in s); up = lambda c: chr(ord(c) - 32) if 'a' <= c <= '~' else c
def key(x, y): r = min(2, max(0, int(y / 1.4))); return min(R[r], key=lambda c: abs(P[c][0] - x))
out = lambda s: s.translate(str.maketrans('{|}~[\\]^', 'äöüßÄÖÜẞ'))
def go(L):
    p = subprocess.Popen([b, lm], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True, bufsize=1)
    def e(*a): p.stdin.write('\t'.join(a) + '\n'); p.stdin.flush(); return json.loads(p.stdout.readline())
    for x in filter(None, par.split(',')): e('set', *x.split('='))
    g = random.Random(5); T = {}; bad = []; caps = []
    def add(k, ok): t = T.setdefault(k, [0, 0]); t[0] += ok; t[1] += 1
    for l in L:
        for m in re.finditer(r"(?<![^\s\"(])[A-Za-z{|}~\[\\\]]+(?=[\s.,!?]|$)", l):
            w = m[0]; c = l[:m.start()][-80:]; at = not re.search(r'(^|[.!?:"] *)$', c)
            if c.strip():
                nx = [x[0] for x in e('next', c)['next']]; add('次1', w in nx[:1]); add('次3', w in nx[:3]); add('次8', w in nx[:8])
            tap = lambda s, sd, c=c: e('tap', c, s, ' '.join('%.3f %.3f' % P[low(x)] for x in s)) if not sd else None
            lw = low(w) if at else w; o = tap(lw, 0); got = o['auto'] or lw
            if at and w[0] != low(w[0]): add('名詞などの大文字', got == w); caps += [out(got)] * (got != w)
            add('正しく打った語を壊した', low(got) != low(w)); add('小文字の語を大文字にした', got != w and low(got) == low(w)) if w == low(w) else None
            if low(got) != low(w): bad.append((out(w), out(got)))
            if len(w) > 3:
                h = (len(w) + 1) // 2; cs = [low(x[0]) for x in e('tap', c, lw[:h], ' '.join('%.3f %.3f' % P[low(x)] for x in lw[:h]))['cands']]
                add('半分1', low(w) in cs[:1]); add('半分3', low(w) in cs[:3]); add('半分8', low(w) in cs[:8])
            for nm, sd in ('ふつうの指', .33), ('ばらつく指', .5):
                xy = [(P[low(x)][0] + g.gauss(0, sd), P[low(x)][1] + g.gauss(0, sd * .9)) for x in w]; s = ''.join(key(*q) for q in xy); r = e('tap', c, s, ' '.join('%.3f %.3f' % q for q in xy))
                add(nm + ' 直す前の誤り', s != low(w)); add(nm + ' 直した後の誤り', low(r['auto'] or s) != low(w))
            a = low(w).translate({ord('{'): 'a', ord('|'): 'o', ord('}'): 'u', ord('~'): 'ss'}); z = low(w).translate({ord('{'): 'ae', ord('|'): 'oe', ord('}'): 'ue', ord('~'): 'ss'})
            for nm, s in ('点を省く', a), ('ae・ss', z):
                if s != low(w): r = tap(s, 0); add(nm + ' 自動', low(r['auto'] or s) == low(w)); add(nm + ' 候補3まで', low(w) in [low(x) for x in [r['auto'] or s] + [x[0] for x in r['cands'][:3]]])
    return T, bad + [('大文字にならない', x) for x in caps]
if __name__ == '__main__':
    L = [l[2:].strip() for l in open(path)]; L = [l for l in L if 20 < len(l) < 300]; random.Random(1).shuffle(L); L = L[:int(n)]
    with Pool(4) as p: Z = p.map(go, [L[i::4] for i in range(4)])
    T = {}
    for t, _ in Z:
        for k, (x, y) in t.items(): q = T.setdefault(k, [0, 0]); q[0] += x; q[1] += y
    print(' | '.join(f'{k} {100 * x / y:.1f}%({y})' if '(' not in k else k for k, (x, y) in T.items()))
    if v: print(sum((b for _, b in Z), [])[:140])
