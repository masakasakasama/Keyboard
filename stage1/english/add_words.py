"""英語の単語データに、外国の地名などのつづりを足す。 add_words.py <en.lm> <places.tsv> <閲覧数のフォルダ> <出力> [自作の語の一覧]
出典は日本語版ウィキペディアの書き出しにあるつづり（CC BY-SA 4.0）。並び順が変わるので、つながりの表の番号も付け直す。"""
import sys, re, struct, glob, math, unicodedata
src, places, pv, out = sys.argv[1:5]
V = {}
for f in glob.glob(pv + '/2026*'):
    for l in open(f, encoding='utf8', errors='ignore'):
        t = l.split(' ')
        if len(t) >= 3 and t[2].isdigit(): V[t[1].replace('_', ' ')] = V.get(t[1].replace('_', ' '), 0) + int(t[2])
b = open(src, 'rb').read(); assert b[:5] == b'ENLM2'; at = 8
S, nb, eb, nt, et, bl = struct.unpack_from('<6I', b, at); at += 24
x = b[at:at + bl].split(b'\0')[:-1]; W = [w.decode() for w in x[::2]]; Dp = [w.decode() for w in x[1::2]]; at += bl
def arr(f, n):
    global at; v = list(struct.unpack_from(f'<{n}{f}', b, at)); at += struct.calcsize(f) * n; return v
uni = arr('H', S)
def heads(n):
    global at; v = [struct.unpack_from('<IIIHH', b, at + 16 * i) for i in range(n)]; at += 16 * n; return v
bh = heads(nb); bid = arr('I', eb); bc = arr('H', eb); th = heads(nt); tid = arr('I', et); tc = arr('H', et); assert at == len(b)
have = set(W); new = {}
for l in open(places, encoding='utf8'):
    t, p, s = l.rstrip('\n').split('\t')
    if not s or not (p == '1' or re.fullmatch('[ァ-ヺー・＝=]+', re.sub(r' \(.*\)$', '', t))) or len(s.split()) > 2: continue
    v = V.get(t, 0)
    if v < 1: continue
    for w in s.split():
        a = unicodedata.normalize('NFKD', w).encode('ascii', 'ignore').decode()
        if re.fullmatch('[A-Z][a-z]{4,17}', a) and a.lower() not in have: new[a.lower()] = (max(v, new.get(a.lower(), (0,))[0]), w if w != a else a)
mine = {}
for l in open(sys.argv[5], encoding='utf8') if len(sys.argv) > 5 else []:
    for w in l.split('#')[0].split():
        if w.lower() not in have: mine[w.lower()] = w if w != w.lower() else ''; new.pop(w.lower(), None)
c = lambda v: int(max(8000, min(9200, 9300 - 180 * math.log2(v + 1))))   # 既存のいちばん珍しい語より少し後ろ
A = sorted([(w, Dp[i], uni[i], i) for i, w in enumerate(W)] + [(w, d, c(v), -1) for w, (v, d) in new.items()] + [(w, d, 7000, -1) for w, d in mine.items()], key=lambda r: r[0].encode())
M = [0] * (S + 1)
for i, r in enumerate(A):
    if r[3] >= 0: M[r[3]] = i
N = len(A); M[S] = N
def table(H, ids, cs):
    two = H is th
    rows = sorted(((M[h[0]], M[h[1]] if two else 0), h) for h in H)
    h2 = []; i2 = []; c2 = []
    for (a, b_), h in rows:
        r = sorted((M[ids[k]], cs[k]) for k in range(h[2], h[2] + h[3])); h2.append(struct.pack('<IIIHH', a, b_, len(i2), h[3], h[4])); i2 += [x[0] for x in r]; c2 += [x[1] for x in r]
    return b''.join(h2) + struct.pack(f'<{len(i2)}I', *i2) + struct.pack(f'<{len(c2)}H', *c2)
blob = b''.join(r[0].encode() + b'\0' + r[1].encode() + b'\0' for r in A)
open(out, 'wb').write(b[:8] + struct.pack('<6I', N, nb, eb, nt, et, len(blob)) + blob + struct.pack(f'<{N}H', *[r[2] for r in A]) + table(bh, bid, bc) + table(th, tid, tc))
print('元', S, '足した', len(new), max(uni)); print(' '.join(list(new)[:40]))
