"""言葉どうしの結びつき（文字を＋打つ、本を＋売る など）の一覧を作る。
  build_colloc.py <3-gram・2-gram のフォルダ> <出力>
日本語ウェブコーパス2010（100回以上）から「名詞＋助詞＋動詞など」を集め、同じ読みになる組どうしで回数を比べて、
はっきり多い方だけを書き出す。Mozc の collocation の仕組みにそのまま渡す。右側は「~＋漢字＋送りがな1字」。"""
import sys, re, glob, subprocess, os, math
from collections import defaultdict, Counter
from multiprocessing import Pool
import fugashi, jaconv
src, outf = sys.argv[1:3]; MIN = int(os.environ.get('MIN', 300)); RATIO = float(os.environ.get('RATIO', 1.5)); BARE = float(os.environ.get('BARE', 3))
COUNTER = set('月日年時分秒回人点本枚件個台歳才度名円位番号話巻章階週泊倍割色中上下前後内外間')   # 数字の後ろによく付く字。助詞なしの組は作らない
P = 'を|が|に|で|と|へ|から'
R3 = rf'^[一-鿿々ァ-ヺーぁ-ゖ]+ ({P}) [一-鿿々]+[ぁ-ゖ]*\t'
R2 = r'^[一-鿿々]+[ぁ-ゖ]*[いなたるうくすつぬむぶぐ] [一-鿿々]+\t'
def grep(f):
    c = Counter(); r = R3 if '3gm' in f else R2
    p = subprocess.Popen(f"xz -dc {f} | rg --no-line-number '{r}'", shell=True, stdout=subprocess.PIPE, text=True, encoding='utf8')
    for l in p.stdout:
        g, n = l.rstrip('\n').split('\t'); t = g.split(' ')
        if len(t) == 2: t = [t[0], '', t[1]]
        m = re.match('[一-鿿々]+[ぁ-ゖ]?', t[2]); c[t[0], t[1], t[2] if len(t[2]) == len(m[0]) else t[2]] += int(n)
    return c
T = None
def init():
    global T; T = fugashi.Tagger()
hira = lambda s: jaconv.kata2hira(s)
def left(w):
    ws = T(w)
    if any(not x.feature.kana or x.feature.kana == '*' for x in ws) and not re.fullmatch('[ぁ-ゖァ-ヺー]+', w): return w, None
    if ws[-1].feature.pos1 in ('助詞', '助動詞', '補助記号') or ws[0].feature.pos2 in ('数詞',) and len(ws) == 1: return w, None
    if w[-1] in 'いなたるうくすつぬむぶぐ' and ws[-1].feature.pos1 in ('動詞', '形容詞', '連体詞', '接尾辞'): mod = 1
    else: mod = 0
    return w, (''.join(hira(x.surface) if re.fullmatch('[ぁ-ゖァ-ヺー]+', x.surface) else hira(x.feature.kana) for x in ws), mod)
def right(w):
    ws = T(w); f = ws[0].feature
    if any(not x.feature.kana or x.feature.kana == '*' for x in ws): return w, None
    r = ''.join(hira(x.feature.kana) for x in ws)
    st = re.match('[一-鿿々]+', w)[0]
    if len(ws) == 1 and f.pos1 in ('動詞', '形容詞'): return w, (r, st, f.lForm)
    return w, (r, st, w)
if __name__ == '__main__':
    fs = sorted(glob.glob(src + '/[23]gm-*.xz'), key=lambda f: -os.path.getsize(f))
    C = Counter()
    with Pool(4) as p:
        for c in p.imap_unordered(grep, fs): C.update(c)
    print('組', len(C), flush=True)
    with Pool(4, init) as p:
        LR = dict(p.imap_unordered(left, {k[0] for k in C}, 2000)); RR = dict(p.imap_unordered(right, {k[2] for k in C}, 2000))
    print('左', len(LR), '右', len(RR), flush=True)
    freq = Counter()
    for (a, q, b), n in C.items(): freq[b] += n
    forms = defaultdict(dict)   # (漢字, 辞書の形) → 活用した形ごとの読み
    for w, v in RR.items():
        if v and freq[w] >= 2000: forms[v[1], v[2]][w] = v[0]
    same = defaultdict(set)     # 読み → その読みになる語
    for lem, fw in forms.items():
        for w, r in fw.items(): same[r].add(lem)
    A = Counter(); B = Counter()
    for (a, q, b), n in C.items():
        l, r = LR[a], RR[b]
        if not l or not r or (r[1], r[2]) not in forms or (not q and not l[1]): continue
        A[a, q, (r[1], r[2])] += n
        if q in ('を', 'が', 'に') and a not in COUNTER: B[a, '', (r[1], r[2])] += n
    out = set()
    for X, minimum, ratio in ((A, MIN, RATIO), (B, MIN * 2, BARE)):
        G = defaultdict(list)   # 同じ読みの組を集める
        for (a, q, lem), n in X.items():
            if n >= 50: G[LR[a][0], q].append((n, a, lem))
        for (lr, q), v in G.items():
            byr = defaultdict(list)
            for n, a, lem in v:
                for w, r in forms[lem].items(): byr[r].append((n, a, w))
            many = len({a for _, a, _ in v}) > 1
            for r, c in byr.items():
                if len(same[r]) < 2 and not many: continue
                c.sort(reverse=True); n, a, w = c[0]
                # 同じ左の語なら書き方の違い（聞く・聴く）も競争相手にする
                if n < minimum: continue
                for m, a, w in c:   # 僅差のものは全部書き、その中の順は Mozc に任せる
                    if m * ratio < n: break
                    out.add(a + q + '~' + re.match('[一-鿿々]+[ぁ-ゖ]?', w)[0])
    open(outf, 'w').write('\n'.join(sorted(out)) + '\n'); print('書き出し', len(out))
    for k in ('日本語を~打っ', '日本語~打っ', '日本語を~売っ', '文字を~打っ', 'メールを~打っ', '本を~売っ', '箸を~使っ', '橋を~渡っ', '写真を~撮っ', '写真~撮っ', '風邪を~引い', '薬を~飲ん', '会社を~辞め', '厚い~本', '暑い~日', '熱い~お'): print(k, k in out, end=' / ')
