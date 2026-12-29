"""かなの並びの自然さの表を作る。 build_kana_lm.py <N-gramのフォルダ> <mozcのdictionary_oss> <出力> [追加の辞書…]
読みの6文字つながりを数え、Witten-Bell で補った確率を、ARPA と同じ「確率＋戻り重み」の形で書く。
字は 7bit ずつ。確率は -log の 1/12 刻み、戻り重みは 1/24 刻み（+64）。環境変数 T で小ささを決める"""
import sys, os, re, glob, lzma, math, struct, pickle
from collections import defaultdict
from multiprocessing import Pool
import fugashi, jaconv
src, dic, outf = sys.argv[1:4]; extra = sys.argv[4:]
N = 6
# 1=行頭。2〜は ぁ(3041)〜ゔ(3094) と ー
code = {'^': 1, 'ー': 90}; code.update({chr(c): c - 0x3041 + 2 for c in range(0x3041, 0x3095)})
T = None
def init():
    global T; T = fugashi.Tagger()
def read(l):
    g, c = l.rsplit('\t', 1); s = g.replace(' ', '').replace('</S>', '').replace('<S>', '')
    if not re.fullmatch('[ぁ-ゖァ-ヺー一-鿿々]+', s): return None
    ws = T(s); o = ''
    for w in ws:
        x = w.surface
        if not re.fullmatch('[ぁ-ゖァ-ヺー]+', x): x = w.feature.kana
        if not x or x == '*': return None
        o += jaconv.kata2hira(x)
    f = ws[0].feature
    return o, f.pos1 not in ('助詞', '助動詞', '接尾辞', '補助記号') and f.pos2 != '非自立可能', int(c) ** .75
def lines():
    for n in (2, 3, 4, 5):
        yield from lzma.open(f'{src}/{n}.xz', 'rt', encoding='utf8', errors='ignore')
def add(C, r, head, w):
    v = ([1] if head else []) + [code[ch] for ch in r if ch in code]
    for i in range(1 if head else 0, len(v)):
        k = 0
        for n in range(1, min(N, i + 1) + 1):
            k |= v[i - n + 1] << (7 * (n - 1)); C[n][k] += w      # 下位が最後の字
if __name__ == '__main__':
    cache = outf + '.counts'
    if not os.path.exists(cache):
        C = [None] + [defaultdict(float) for _ in range(N)]; m = 0
        with Pool(4, init) as p:
            for x in p.imap_unordered(read, lines(), 5000):
                if x: add(C, *x); m += 1
        for n in range(3, N + 1): C[n] = {k: c for k, c in C[n].items() if c >= 3}
        pickle.dump([None] + [dict(x) for x in C[1:]], open(cache, 'wb')); print('文', m, flush=True)
        if os.environ.get('ONLY_COUNT'): sys.exit()
    C = [None] + [defaultdict(float, x) for x in pickle.load(open(cache, 'rb'))[1:]]
    for fn in glob.glob(dic + '/dictionary0*.txt') + extra:
        for l in open(fn, encoding='utf8'):
            k, a, b, c, s = l.rstrip('\n').split('\t')[:5]
            if re.fullmatch('[ぁ-ゔー]+', k) and len(k) >= 2: add(C, k, True, 3e6 * math.exp(-int(c) / 500) + 2)
    # Witten-Bell。効き目の小さい並びは捨てる: 回数 × |ln(この並びの確率 / 短い並びからの見積もり)| が T 未満
    T = float(os.environ.get('T', 0)); tot = sum(C[1].values()); V = 86
    P = [None] + [{} for _ in range(N)]; bow = {}; MINC = [0, 0, 5, 20, 60, 150, 300]
    for k, c in C[1].items(): P[1][k] = .999 * c / tot + .001 / V
    for n in range(2, N + 1):
        S = defaultdict(float); D = defaultdict(int); L = P[n - 1]; low = (1 << 7 * (n - 1)) - 1
        for k, c in C[n].items(): S[k >> 7] += c; D[k >> 7] += 1
        used = defaultdict(float); lowu = defaultdict(float)
        for k, c in C[n].items():
            if c < MINC[n]: continue
            h = k >> 7; lam = S[h] / (S[h] + 40 * D[h]); pl = L.get(k & low)
            if pl is None:
                if n > 3: continue
                pl = P[1].get(k & 127, 1e-6)
            v = lam * c / S[h] + (1 - lam) * pl
            if n > 3 and T and c * abs(math.log(v / pl)) < T: continue
            P[n][k] = v; used[h] += v; lowu[h] += pl
        for h, u in used.items(): bow[n - 1, h] = max(1e-4, 1 - u) / max(1e-4, 1 - lowu[h])
        C[n] = None
    rows = []
    for n in range(1, N + 1):
        for k, v in P[n].items():
            a = min(255, round(-math.log(v) * 12)); w = bow.get((n, k), 1); b = min(255, max(0, round(-math.log(w) * 24) + 64))
            rows.append((k, a, b))
    rows.sort(); print('行', [len(x) for x in P[1:]], len(rows))
    # 書き方: 行数(4バイト) | 字の並びの差(可変長) | 確率の列 | 戻り重みの列。xz でよく縮む
    d = bytearray(); prev = 0
    for k, _, _ in rows:
        x = k - prev; prev = k
        while x > 127: d.append(x & 127 | 128); x >>= 7
        d.append(x)
    open(outf, 'wb').write(struct.pack('<I', len(rows)) + bytes(d) + bytes(r[1] for r in rows) + bytes(r[2] for r in rows))
